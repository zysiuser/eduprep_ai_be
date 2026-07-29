package com.company.be.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores each assessment's individual answers and computes a student's insights
 * filtered by subject. Every answered question persists both subject and topic so
 * that All-Subjects sessions still contribute to the correct subject's analytics.
 */
@Service
public class InsightService {

    private static final double STRONG = 75.0;
    private static final double WEAK   = 50.0;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final MasteryService masteryService;

    public InsightService(JdbcTemplate jdbc, ObjectMapper mapper, MasteryService masteryService) {
        this.jdbc   = jdbc;
        this.mapper = mapper;
        this.masteryService = masteryService;
    }

    /* ============================== WRITE ============================== */

    @Transactional
    public Map<String, Object> saveAssessment(Map<String, Object> payload) {
        long userId = ((Number) payload.get("userId")).longValue();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> answers =
                (List<Map<String, Object>>) payload.getOrDefault("answers", List.of());
        int timeSec = payload.get("timeSec") != null
                ? ((Number) payload.get("timeSec")).intValue() : 0;

        int total   = answers.size();
        int correct = (int) answers.stream().filter(a -> Boolean.TRUE.equals(a.get("isCorrect"))).count();
        double accuracy = total > 0 ? Math.round(correct * 1000.0 / total) / 10.0 : 0.0;

        String ref = "ASSESSMENT-" + System.currentTimeMillis();
        jdbc.update(
            "INSERT INTO assessment_insights "
            + "(user_id, assessment_ref, raw_payload, total_questions, correct_count, accuracy, time_sec) "
            + "VALUES (?,?,?,?,?,?,?)",
            userId, ref, toJson(payload), total, correct, accuracy, timeSec);
        Long assessmentId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        for (Map<String, Object> a : answers) {
            Long qid = a.get("questionId") != null ? ((Number) a.get("questionId")).longValue() : null;
            jdbc.update(
                "INSERT INTO assessment_answers "
                + "(assessment_id, user_id, question_id, subject, topic, selected, correct, is_correct) "
                + "VALUES (?,?,?,?,?,?,?,?)",
                assessmentId, userId, qid,
                str(a.get("subject")), str(a.get("topic")),
                str(a.get("selected")), str(a.get("correct")),
                Boolean.TRUE.equals(a.get("isCorrect")) ? 1 : 0);
        }

        // Update adaptive mastery + spaced-repetition schedule from this assessment.
        masteryService.recordAssessment(userId, answers);

        // Weak topics in this assessment (for results screen)
        Map<String, int[]> byTopic = new LinkedHashMap<>();
        for (Map<String, Object> a : answers) {
            String t = a.get("topic") != null ? a.get("topic").toString() : "General";
            int[] s  = byTopic.computeIfAbsent(t, k -> new int[2]);
            if (Boolean.TRUE.equals(a.get("isCorrect"))) s[0]++;
            s[1]++;
        }
        List<String> weak = new ArrayList<>();
        byTopic.forEach((t, s) -> { if (s[0] < s[1]) weak.add(t); });

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("assessmentId", assessmentId);
        r.put("total",        total);
        r.put("correct",      correct);
        r.put("accuracy",     accuracy);
        r.put("weak",         weak);
        return r;
    }

    /* ============================== READ (subject-filtered) ============================== */

    public Map<String, Object> getForUser(long userId, String subject) {
        Map<String, Object> resp = new LinkedHashMap<>();

        // -- totals for this subject --
        Map<String, Object> totals = jdbc.queryForMap(
            "SELECT COUNT(*) AS total, COALESCE(SUM(is_correct),0) AS correct "
            + "FROM assessment_answers WHERE user_id=? AND subject=?",
            userId, subject);
        long total = ((Number) totals.get("total")).longValue();

        if (total == 0) {
            resp.put("hasData", false);
            resp.put("summary",         List.of());
            resp.put("aiInsights",      List.of());
            resp.put("subjects",        List.of());
            resp.put("accuracyTrend",   List.of());
            resp.put("recommendations", List.of());
            return resp;
        }

        long   correct  = ((Number) totals.get("correct")).longValue();
        double accuracy = Math.round(correct * 1000.0 / total) / 10.0;

        // -- time spent across assessments that touched this subject --
        long secs = subjectTimeSec(userId, subject);
        double hours = Math.round(secs / 3600.0 * 100.0) / 100.0;

        long streak = currentStreak(userId, subject);

        // -- per-topic mastery --
        List<Map<String, Object>> topicRows = jdbc.queryForList(
            "SELECT topic, COUNT(*) AS total, COALESCE(SUM(is_correct),0) AS correct "
            + "FROM assessment_answers WHERE user_id=? AND subject=? "
            + "GROUP BY topic ORDER BY topic",
            userId, subject);

        List<String> strengths = new ArrayList<>();
        List<String> moderate  = new ArrayList<>();
        List<String> needsWork = new ArrayList<>();
        String topStrength = null, focusArea = null;
        double bestAcc = -1, worstAcc = 101;

        for (Map<String, Object> tr : topicRows) {
            String t  = (String) tr.get("topic");
            long   tt = ((Number) tr.get("total")).longValue();
            long   tc = ((Number) tr.get("correct")).longValue();
            double ta = tt > 0 ? tc * 100.0 / tt : 0;
            if      (ta >= STRONG) strengths.add(t);
            else if (ta >= WEAK)   moderate.add(t);
            else                   needsWork.add(t);
            if (ta > bestAcc)  { bestAcc = ta;  topStrength = t; }
            if (ta < worstAcc) { worstAcc = ta; focusArea   = t; }
        }

        // -- summary cards --
        List<Map<String, Object>> summary = new ArrayList<>();
        summary.add(metricOut("questions_practiced", total,    Map.of()));
        summary.add(metricOut("accuracy_rate",       accuracy, Map.of("unit", "%")));
        summary.add(metricOut("learning_streak",     streak,   Map.of("unit", "days")));
        summary.add(metricOut("study_hours",         hours,    Map.of("unit", "hours")));

        // -- AI insights (subject-aware) --
        long assessmentCount = subjectAssessmentCount(userId, subject);
        boolean hasFocus = focusArea != null && worstAcc < STRONG;
        String ps = "Across " + assessmentCount + " assessment"
                + (assessmentCount == 1 ? "" : "s")
                + " you've answered " + total + " " + subject + " questions at "
                + accuracy + "% accuracy."
                + (topStrength != null ? " Strongest topic: " + topStrength + "." : "")
                + (hasFocus ? " Focus on " + focusArea + " to improve your score." : "");

        List<Map<String, Object>> ai = new ArrayList<>();
        ai.add(aiOut("personalized_summary", ps));
        ai.add(aiOut("top_strength",  topStrength != null ? topStrength : "—"));
        ai.add(aiOut("focus_area",    hasFocus ? focusArea : "—"));
        ai.add(aiOut("today_target",  50));
        ai.add(aiOut("predicted_gain", "+3% to +5% accuracy"));

        // -- subject mastery (single entry for the requested subject) --
        Map<String, Object> subjectEntry = new LinkedHashMap<>();
        subjectEntry.put("subject",    subject);
        subjectEntry.put("mastery",    accuracy);
        subjectEntry.put("questions",  total);
        subjectEntry.put("strengths",  strengths);
        subjectEntry.put("moderate",   moderate);
        subjectEntry.put("needs_work", needsWork);

        // -- accuracy trend: one data point per assessment (for this subject) --
        List<Map<String, Object>> trendRows = jdbc.queryForList(
            "SELECT aa.assessment_id, "
            + "ROUND(SUM(aa.is_correct)*100.0/COUNT(*), 1) AS accuracy "
            + "FROM assessment_answers aa "
            + "WHERE aa.user_id=? AND aa.subject=? "
            + "GROUP BY aa.assessment_id "
            + "ORDER BY aa.assessment_id",
            userId, subject);

        List<Map<String, Object>> trend = new ArrayList<>();
        int idx = 1;
        for (Map<String, Object> tr : trendRows) {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("day",      "T" + idx++);
            pt.put("accuracy", tr.get("accuracy"));
            trend.add(pt);
        }

        // -- recommendations: weak topics for this subject --
        List<Map<String, Object>> recs = new ArrayList<>();
        for (String w : needsWork) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("subject",  subject);
            m.put("topic",    w);
            m.put("priority", "High");
            recs.add(m);
        }
        for (String m2 : moderate) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("subject",  subject);
            m.put("topic",    m2);
            m.put("priority", "Medium");
            recs.add(m);
        }

        resp.put("hasData",         true);
        resp.put("summary",         summary);
        resp.put("aiInsights",      ai);
        resp.put("subjects",        List.of(subjectEntry));
        resp.put("accuracyTrend",   trend);
        resp.put("recommendations", recs);
        return resp;
    }

    /* ============================== helpers ============================== */

    private long subjectAssessmentCount(long userId, String subject) {
        Long n = jdbc.queryForObject(
            "SELECT COUNT(DISTINCT assessment_id) FROM assessment_answers "
            + "WHERE user_id=? AND subject=?", Long.class, userId, subject);
        return n == null ? 0 : n;
    }

    private long subjectTimeSec(long userId, String subject) {
        // Sum time_sec from assessment_insights rows that included at least one
        // answer for this subject (may count overlapping All-Subjects sessions,
        // but gives a reasonable proxy for time invested per subject).
        Long secs = jdbc.queryForObject(
            "SELECT COALESCE(SUM(ai.time_sec),0) FROM assessment_insights ai "
            + "WHERE ai.user_id=? AND ai.id IN ("
            + "  SELECT DISTINCT assessment_id FROM assessment_answers "
            + "  WHERE user_id=? AND subject=?)",
            Long.class, userId, userId, subject);
        return secs == null ? 0 : secs;
    }

    private long currentStreak(long userId, String subject) {
        List<LocalDate> dates = jdbc.query(
            "SELECT DISTINCT DATE(ai.created_at) AS d "
            + "FROM assessment_insights ai "
            + "WHERE ai.user_id=? AND ai.id IN ("
            + "  SELECT DISTINCT assessment_id FROM assessment_answers "
            + "  WHERE user_id=? AND subject=?) "
            + "ORDER BY d",
            (rs, n) -> rs.getDate("d").toLocalDate(), userId, userId, subject);
        if (dates.isEmpty()) return 0;
        long streak = 1;
        for (int i = dates.size() - 1; i > 0; i--) {
            if (dates.get(i - 1).plusDays(1).equals(dates.get(i))) streak++;
            else break;
        }
        return streak;
    }

    private Map<String, Object> metricOut(String name, Object value, Map<String, Object> meta) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name",  name);
        m.put("value", value);
        m.put("meta",  meta);
        return m;
    }

    private Map<String, Object> aiOut(String name, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name",  name);
        m.put("value", value);
        return m;
    }

    private String str(Object o) { return o == null ? null : o.toString(); }

    private String toJson(Object o) {
        try { return mapper.writeValueAsString(o); } catch (Exception e) { return null; }
    }
}