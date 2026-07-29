package com.company.be.service;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tracks per-topic mastery and drives spaced-repetition scheduling so the AI can
 * behave like an adaptive tutor:
 *   - a topic scored >= threshold in an assessment is marked MASTERED and scheduled
 *     for revision after a widening interval (3 → 7 → 14 → 30 days by default);
 *   - a topic below threshold stays LEARNING and needs reinforcement now;
 *   - mastered topics are not re-recommended until their revision becomes due.
 *
 * The backing table is created lazily (CREATE TABLE IF NOT EXISTS) so it works on
 * both MySQL and the H2 test profile without a migration step.
 */
@Service
public class MasteryService {

    private static final Logger log = LoggerFactory.getLogger(MasteryService.class);

    private final JdbcTemplate jdbc;

    @Value("${mastery.threshold:85}")
    private double threshold;

    private int[] intervals = {3, 7, 14, 30};

    public MasteryService(JdbcTemplate jdbc,
                          @Value("${mastery.revision-intervals-days:3,7,14,30}") String intervalsCsv) {
        this.jdbc = jdbc;
        try {
            int[] parsed = Arrays.stream(intervalsCsv.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty())
                    .mapToInt(Integer::parseInt).toArray();
            if (parsed.length > 0) this.intervals = parsed;
        } catch (Exception ignored) { /* keep defaults */ }
    }

    public double getThreshold() { return threshold; }

    @PostConstruct
    public void ensureTable() {
        jdbc.execute(
            "CREATE TABLE IF NOT EXISTS topic_mastery ("
            + " id BIGINT AUTO_INCREMENT PRIMARY KEY,"
            + " user_id BIGINT NOT NULL,"
            + " subject VARCHAR(50) NOT NULL,"
            + " topic VARCHAR(255) NOT NULL,"
            + " status VARCHAR(20) NOT NULL,"
            + " best_score DOUBLE DEFAULT 0,"
            + " attempts INT DEFAULT 0,"
            + " revision_stage INT DEFAULT 0,"
            + " mastered_at TIMESTAMP NULL,"
            + " revision_due_at TIMESTAMP NULL,"
            + " updated_at TIMESTAMP NULL,"
            + " CONSTRAINT uk_topic_mastery UNIQUE (user_id, subject, topic))");
    }

    /* ============================== WRITE ============================== */

    /**
     * Update mastery from a just-submitted assessment's answers. Each answer carries
     * subject + topic; we score per (subject, topic) and apply the mastery/spaced-
     * repetition rules. Never throws into the caller's transaction path.
     */
    public void recordAssessment(long userId, List<Map<String, Object>> answers) {
        if (answers == null || answers.isEmpty()) return;
        try {
            // aggregate per (subject|topic)
            Map<String, int[]> agg = new LinkedHashMap<>(); // key -> [correct, total]
            Map<String, String[]> meta = new LinkedHashMap<>(); // key -> [subject, topic]
            for (Map<String, Object> a : answers) {
                String subject = str(a.get("subject"));
                String topic   = str(a.get("topic"));
                if (subject == null || topic == null || topic.isBlank()) continue;
                String key = subject + "||" + topic;
                int[] s = agg.computeIfAbsent(key, k -> new int[2]);
                if (Boolean.TRUE.equals(a.get("isCorrect"))) s[0]++;
                s[1]++;
                meta.putIfAbsent(key, new String[]{ subject, topic });
            }

            Instant now = Instant.now();
            for (Map.Entry<String, int[]> e : agg.entrySet()) {
                int[] s = e.getValue();
                if (s[1] == 0) continue;
                double acc = s[0] * 100.0 / s[1];
                String[] m = meta.get(e.getKey());
                upsertTopic(userId, m[0], m[1], acc, now);
            }
        } catch (Exception ex) {
            log.warn("Mastery update skipped: {}", ex.getMessage());
        }
    }

    private void upsertTopic(long userId, String subject, String topic, double acc, Instant now) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT best_score, attempts, revision_stage FROM topic_mastery "
            + "WHERE user_id=? AND subject=? AND topic=?", userId, subject, topic);

        double prevBest = 0; int attempts = 0; int stage = 0;
        boolean exists = !rows.isEmpty();
        if (exists) {
            Map<String, Object> r = rows.get(0);
            prevBest = toD(r.get("best_score"));
            attempts = (int) toL(r.get("attempts"));
            stage    = (int) toL(r.get("revision_stage"));
        }

        double bestScore = Math.max(prevBest, acc);
        int newAttempts  = attempts + 1;
        boolean mastered = acc >= threshold;

        String status;
        Timestamp masteredAt = null;
        Timestamp revisionDue = null;
        int newStage = stage;

        if (mastered) {
            status = "MASTERED";
            int idx = Math.min(stage, intervals.length - 1);
            int days = intervals[idx];
            masteredAt  = Timestamp.from(now);
            revisionDue = Timestamp.from(now.plus(days, ChronoUnit.DAYS));
            newStage = stage + 1; // widen the next interval
        } else {
            status = "LEARNING"; // needs reinforcement now; no future due date
        }

        Timestamp updatedAt = Timestamp.from(now);
        if (exists) {
            jdbc.update(
                "UPDATE topic_mastery SET status=?, best_score=?, attempts=?, revision_stage=?, "
                + "mastered_at=COALESCE(?, mastered_at), revision_due_at=?, updated_at=? "
                + "WHERE user_id=? AND subject=? AND topic=?",
                status, bestScore, newAttempts, newStage, masteredAt, revisionDue, updatedAt,
                userId, subject, topic);
        } else {
            jdbc.update(
                "INSERT INTO topic_mastery "
                + "(user_id, subject, topic, status, best_score, attempts, revision_stage, "
                + " mastered_at, revision_due_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
                userId, subject, topic, status, bestScore, newAttempts, newStage,
                masteredAt, revisionDue, updatedAt);
        }
    }

    /* ============================== READ ============================== */

    /**
     * Mastery snapshot for the given subjects. Returns two lists:
     *   masteredTopics       — all currently mastered topics (with revision due date + dueForRevision flag)
     *   topicsDueForRevision — mastered topics whose revision_due_at has passed
     */
    public Map<String, Object> snapshot(long userId, List<String> subjects) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> mastered = new ArrayList<>();
        List<Map<String, Object>> dueForRevision = new ArrayList<>();
        if (subjects == null || subjects.isEmpty()) {
            out.put("masteredTopics", mastered);
            out.put("topicsDueForRevision", dueForRevision);
            return out;
        }

        String in = String.join(",", java.util.Collections.nCopies(subjects.size(), "?"));
        Object[] args = new Object[subjects.size() + 1];
        args[0] = userId;
        for (int i = 0; i < subjects.size(); i++) args[i + 1] = subjects.get(i);

        List<Map<String, Object>> rows;
        try {
            rows = jdbc.queryForList(
                "SELECT subject, topic, status, best_score, revision_due_at FROM topic_mastery "
                + "WHERE user_id=? AND subject IN (" + in + ") AND status='MASTERED' "
                + "ORDER BY revision_due_at", args);
        } catch (Exception e) {
            rows = List.of();
        }

        Instant now = Instant.now();
        for (Map<String, Object> r : rows) {
            Object dueObj = r.get("revision_due_at");
            Instant due = dueObj instanceof Timestamp ? ((Timestamp) dueObj).toInstant() : null;
            boolean isDue = due != null && !due.isAfter(now);
            long daysUntil = due != null ? ChronoUnit.DAYS.between(now, due) : -1;

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("subject", r.get("subject"));
            m.put("topic", r.get("topic"));
            m.put("bestScore", r.get("best_score"));
            m.put("revisionDueAt", due != null ? due.toString() : null);
            m.put("daysUntilRevision", daysUntil);
            m.put("dueForRevision", isDue);
            mastered.add(m);
            if (isDue) dueForRevision.add(m);
        }
        out.put("masteredTopics", mastered);
        out.put("topicsDueForRevision", dueForRevision);
        return out;
    }

    /* ============================== helpers ============================== */

    private static String str(Object o) { return o == null ? null : o.toString(); }
    private static long   toL(Object o) { return o instanceof Number ? ((Number) o).longValue() : 0L; }
    private static double toD(Object o) { return o instanceof Number ? ((Number) o).doubleValue() : 0.0; }
}