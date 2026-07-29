package com.company.be.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a rich, structured learning-analytics snapshot for a student, used as the
 * grounding context for AI-generated "Recommended Next Steps". Reuses the existing
 * {@link InsightService} (unmodified) for base metrics and adds a few extra
 * subject-scoped queries (recent mistakes, topic-wise accuracy, difficulty mix).
 *
 * Supports a single subject (Biology / Physics / Chemistry) or the aggregate
 * pseudo-subject "All Subjects".
 */
@Service
public class LearningAnalyticsService {

    private static final List<String> ALL = List.of("Biology", "Physics", "Chemistry");

    private final JdbcTemplate jdbc;
    private final InsightService insights;
    private final MasteryService mastery;

    public LearningAnalyticsService(JdbcTemplate jdbc, InsightService insights, MasteryService mastery) {
        this.jdbc = jdbc;
        this.insights = insights;
        this.mastery = mastery;
    }

    public boolean isAllSubjects(String subject) {
        return subject == null || subject.equalsIgnoreCase("All")
                || subject.equalsIgnoreCase("All Subjects");
    }

    /** True when the student has any answered questions for this scope. */
    public boolean hasData(long userId, String subject) {
        List<String> subs = isAllSubjects(subject) ? ALL : List.of(subject);
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM assessment_answers WHERE user_id=? AND subject IN ("
                        + placeholders(subs.size()) + ")",
                Long.class, prepend(userId, subs));
        return n != null && n > 0;
    }

    /**
     * Returns a structured analytics map for the given scope. Keys mirror the fields
     * an experienced NEET mentor would want before advising the student.
     */
    public Map<String, Object> build(long userId, String subject, String studentName) {
        boolean all = isAllSubjects(subject);
        List<String> subs = all ? ALL : List.of(subject);
        String scopeLabel = all ? "All Subjects" : subject;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("studentName", studentName != null && !studentName.isBlank()
                ? studentName : lookupName(userId));
        out.put("selectedSubject", scopeLabel);
        // Subjects a recommendation may belong to for this request. In single-subject
        // mode this is the one subject, so every recommendation stays in-subject.
        out.put("recommendationSubjects", subs);

        // ---- totals ----
        Map<String, Object> totals = jdbc.queryForMap(
                "SELECT COUNT(*) AS total, COALESCE(SUM(is_correct),0) AS correct "
                        + "FROM assessment_answers WHERE user_id=? AND subject IN ("
                        + placeholders(subs.size()) + ")",
                prepend(userId, subs));
        long total   = num(totals.get("total"));
        long correct = num(totals.get("correct"));
        long wrong   = total - correct;
        double accuracy = total > 0 ? Math.round(correct * 1000.0 / total) / 10.0 : 0.0;

        out.put("questionsAttempted", total);
        out.put("correctAnswers", correct);
        out.put("wrongAnswers", wrong);
        out.put("accuracy", accuracy);
        out.put("targetAccuracy", 85);

        // ---- streak + time (reuse per-subject helpers via getForUser summary) ----
        long streak = 0;
        double hours = 0;
        for (String s : subs) {
            Map<String, Object> base = insights.getForUser(userId, s);
            if (Boolean.TRUE.equals(base.get("hasData"))) {
                for (Object mObj : (List<?>) base.get("summary")) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) mObj;
                    if ("learning_streak".equals(m.get("name")))
                        streak = Math.max(streak, num(m.get("value")));
                    if ("study_hours".equals(m.get("name")))
                        hours += toDouble(m.get("value"));
                }
            }
        }
        out.put("learningStreak", streak);
        out.put("timeSpentHours", Math.round(hours * 100.0) / 100.0);

        // ---- topic-wise accuracy + strong/weak classification ----
        List<Map<String, Object>> topicRows = jdbc.queryForList(
                "SELECT subject, topic, COUNT(*) AS total, COALESCE(SUM(is_correct),0) AS correct "
                        + "FROM assessment_answers WHERE user_id=? AND subject IN ("
                        + placeholders(subs.size()) + ") "
                        + "GROUP BY subject, topic ORDER BY subject, topic",
                prepend(userId, subs));

        List<Map<String, Object>> topicAccuracy = new ArrayList<>();
        List<String> strong = new ArrayList<>();
        List<String> weak = new ArrayList<>();
        for (Map<String, Object> tr : topicRows) {
            long tt = num(tr.get("total"));
            long tc = num(tr.get("correct"));
            double ta = tt > 0 ? Math.round(tc * 1000.0 / tt) / 10.0 : 0;
            String label = all ? tr.get("subject") + " · " + tr.get("topic")
                               : String.valueOf(tr.get("topic"));
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("topic", label);
            t.put("subject", String.valueOf(tr.get("subject")));
            t.put("accuracy", ta);
            t.put("attempts", tt);
            topicAccuracy.add(t);
            if (ta >= 75) strong.add(label);
            else if (ta < 50) weak.add(label);
        }
        out.put("topicWiseAccuracy", topicAccuracy);
        out.put("strongTopics", strong);
        out.put("weakTopics", weak);

        // ---- recently practiced topics (last 15 answers) ----
        List<String> recentTopics = jdbc.query(
                "SELECT topic FROM assessment_answers "
                        + "WHERE user_id=? AND subject IN (" + placeholders(subs.size()) + ") "
                        + "GROUP BY topic ORDER BY MAX(id) DESC LIMIT 15",
                (rs, i) -> rs.getString("topic"), prepend(userId, subs));
        out.put("recentlyPracticedTopics", recentTopics);

        // ---- recently incorrect questions (last 8 wrong answers) ----
        List<Map<String, Object>> recentWrong = jdbc.query(
                "SELECT subject, topic, selected, correct FROM assessment_answers "
                        + "WHERE user_id=? AND subject IN (" + placeholders(subs.size() ) + ") "
                        + "AND is_correct=0 ORDER BY id DESC LIMIT 8",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("subject", rs.getString("subject"));
                    m.put("topic", rs.getString("topic"));
                    m.put("chosen", rs.getString("selected"));
                    m.put("correct", rs.getString("correct"));
                    return m;
                }, prepend(userId, subs));
        out.put("recentlyIncorrectQuestions", recentWrong);

        // ---- improvement trend + assessment scores (per-assessment accuracy) ----
        List<Double> trend = jdbc.query(
                "SELECT ROUND(SUM(is_correct)*100.0/COUNT(*),1) AS acc "
                        + "FROM assessment_answers WHERE user_id=? AND subject IN ("
                        + placeholders(subs.size()) + ") "
                        + "GROUP BY assessment_id ORDER BY assessment_id",
                (rs, i) -> rs.getDouble("acc"), prepend(userId, subs));
        out.put("previousAssessmentScores", trend);
        out.put("latestAssessmentScore", trend.isEmpty() ? null : trend.get(trend.size() - 1));
        String direction = "flat";
        if (trend.size() >= 2) {
            double delta = trend.get(trend.size() - 1) - trend.get(0);
            direction = delta > 2 ? "improving" : delta < -2 ? "declining" : "flat";
        }
        out.put("improvementTrend", direction);

        // ---- adaptive mastery + spaced repetition ----
        out.put("masteryThreshold", mastery.getThreshold());
        Map<String, Object> snap = mastery.snapshot(userId, subs);
        out.put("masteredTopics", snap.get("masteredTopics"));
        out.put("topicsDueForRevision", snap.get("topicsDueForRevision"));

        // ---- topics just assessed (most recent assessment) with per-topic score ----
        // Drives the "mastered → schedule revision / recommend next" vs "reinforce"
        // decision for the AI.
        out.put("latestAssessmentTopics", latestAssessmentTopics(userId, subs, all));

        // ---- learning-path candidates (curriculum topics for these subjects) ----
        out.put("learningPathCandidates", curriculumTopics(subs));

        return out;
    }

    /** Per-topic accuracy for the student's most recent assessment within scope. */
    private List<Map<String, Object>> latestAssessmentTopics(long userId, List<String> subs, boolean all) {
        List<Map<String, Object>> result = new ArrayList<>();
        Long lastId;
        try {
            lastId = jdbc.queryForObject(
                "SELECT MAX(assessment_id) FROM assessment_answers WHERE user_id=? AND subject IN ("
                        + placeholders(subs.size()) + ")", Long.class, prepend(userId, subs));
        } catch (Exception e) { lastId = null; }
        if (lastId == null) return result;

        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT subject, topic, COUNT(*) AS total, COALESCE(SUM(is_correct),0) AS correct "
            + "FROM assessment_answers WHERE user_id=? AND assessment_id=? "
            + "GROUP BY subject, topic ORDER BY subject, topic", userId, lastId);
        for (Map<String, Object> r : rows) {
            long tt = num(r.get("total"));
            long tc = num(r.get("correct"));
            double ta = tt > 0 ? Math.round(tc * 1000.0 / tt) / 10.0 : 0;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("topic", all ? r.get("subject") + " · " + r.get("topic") : r.get("topic"));
            m.put("score", ta);
            m.put("mastered", ta >= mastery.getThreshold());
            result.add(m);
        }
        return result;
    }

    /** Curriculum topic names for the given subjects (from the topics table). */
    private List<String> curriculumTopics(List<String> subs) {
        List<String> out = new ArrayList<>();
        for (String s : subs) {
            try {
                out.addAll(jdbc.query(
                    "SELECT name FROM topics WHERE UPPER(subject)=? ORDER BY name",
                    (rs, i) -> rs.getString("name"), s.toUpperCase()));
            } catch (Exception ignored) { /* topics table optional */ }
        }
        return out;
    }

    /* ---- helpers ---- */

    private String lookupName(long userId) {
        try {
            String n = jdbc.queryForObject(
                    "SELECT name FROM users WHERE id=?", String.class, userId);
            return n != null ? n : "Student";
        } catch (Exception e) {
            return "Student";
        }
    }

    private static String placeholders(int n) {
        return String.join(",", java.util.Collections.nCopies(n, "?"));
    }

    private static Object[] prepend(long userId, List<String> subs) {
        Object[] args = new Object[subs.size() + 1];
        args[0] = userId;
        for (int i = 0; i < subs.size(); i++) args[i + 1] = subs.get(i);
        return args;
    }

    private static long num(Object o) {
        return o instanceof Number ? ((Number) o).longValue() : 0L;
    }

    private static double toDouble(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : 0.0;
    }
}