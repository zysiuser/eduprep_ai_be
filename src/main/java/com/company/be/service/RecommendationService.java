package com.company.be.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Generates fully AI-driven "Recommended Next Steps" using a locally running
 * Ollama instance. No recommendations are hardcoded — every card is produced by
 * the model from the student's structured learning analytics.
 *
 * Results are cached per (userId, subject) for a configurable number of hours
 * (default 12). Callers pass refresh=true to bypass the cache (e.g. after a new
 * quiz/assessment, practising a topic, or switching subject).
 */
@Service
public class RecommendationService {

    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);

    private final LearningAnalyticsService analytics;
    private final ObjectMapper mapper;
    private final HttpClient http;

    @Value("${ollama.enabled:true}")
    private boolean enabled;
    @Value("${ollama.base-url:http://localhost:11434}")
    private String baseUrl;
    @Value("${ollama.model:llama3.1:8b}")
    private String primaryModel;
    @Value("${ollama.fallback-models:qwen2.5:7b,mistral,phi4}")
    private String fallbackModelsCsv;
    @Value("${ollama.timeout-seconds:60}")
    private int timeoutSeconds;
    @Value("${ollama.cache-hours:12}")
    private long cacheHours;

    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public RecommendationService(LearningAnalyticsService analytics, ObjectMapper mapper) {
        this.analytics = analytics;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    private record Cached(Map<String, Object> body, Instant at) {}

    /* ============================== public API ============================== */

    public Map<String, Object> getRecommendations(long userId, String subject,
                                                  String studentName, boolean refresh) {
        String scope = analytics.isAllSubjects(subject) ? "All Subjects" : subject;

        if (!analytics.hasData(userId, scope)) {
            return notReady("No practice data yet for " + scope
                    + ". Complete an assessment to unlock personalized recommendations.");
        }

        String key = userId + "::" + scope;
        if (!refresh) {
            Cached c = cache.get(key);
            if (c != null && Duration.between(c.at(), Instant.now()).toHours() < cacheHours) {
                Map<String, Object> cached = new LinkedHashMap<>(c.body());
                cached.put("cached", true);
                return cached;
            }
        }

        if (!enabled) {
            return unavailable();
        }

        try {
            Map<String, Object> data = analytics.build(userId, scope, studentName);
            String prompt = buildPrompt(data);
            String raw = callOllama(prompt);
            Map<String, Object> parsed = parse(raw, scope, data);
            cache.put(key, new Cached(parsed, Instant.now()));
            return parsed;
        } catch (Exception e) {
            log.warn("Ollama recommendation generation failed: {}", e.getMessage());
            return unavailable();
        }
    }

    /* ============================== Ollama call ============================== */

    private List<String> modelChain() {
        List<String> models = new ArrayList<>();
        models.add(primaryModel);
        for (String m : fallbackModelsCsv.split(",")) {
            String t = m.trim();
            if (!t.isEmpty() && !models.contains(t)) models.add(t);
        }
        return models;
    }

    private String callOllama(String prompt) throws Exception {
        Exception last = null;
        for (String model : modelChain()) {
            try {
                Map<String, Object> reqBody = new LinkedHashMap<>();
                reqBody.put("model", model);
                reqBody.put("prompt", prompt);
                reqBody.put("stream", false);
                reqBody.put("format", "json");
                Map<String, Object> options = new LinkedHashMap<>();
                options.put("temperature", 0.4);
                reqBody.put("options", options);

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl.replaceAll("/+$", "") + "/api/generate"))
                        .timeout(Duration.ofSeconds(timeoutSeconds))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(reqBody)))
                        .build();

                HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() / 100 != 2) {
                    last = new RuntimeException("Ollama HTTP " + resp.statusCode()
                            + " for model " + model);
                    continue;
                }
                JsonNode node = mapper.readTree(resp.body());
                String response = node.path("response").asText("");
                if (response.isBlank()) {
                    last = new RuntimeException("Empty response from model " + model);
                    continue;
                }
                log.info("Ollama recommendations generated with model {}", model);
                return response;
            } catch (Exception e) {
                last = e;
                log.debug("Model {} failed: {}", model, e.getMessage());
            }
        }
        throw last != null ? last : new RuntimeException("No Ollama model available");
    }

    /* ============================== prompt ============================== */

    private String buildPrompt(Map<String, Object> data) {
        String dataJson;
        try {
            dataJson = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(data);
        } catch (Exception e) {
            dataJson = String.valueOf(data);
        }

        return """
You are an experienced NEET mentor advising a student. Analyze the student's
learning analytics and generate a personalized set of actionable next steps.

Base every recommendation strictly on the DATA below — consider strengths,
weaknesses, learning pattern, recent mistakes, revision needs, consistency,
and confidence level. Do NOT invent facts that are not supported by the data.

Recommendation logic to apply where the data supports it:
- Retry incorrect questions when repeated/recent mistakes exist.
- Practice or review notes for weak topics (accuracy below 50%%).
- Recommend revision for topics not practiced recently.
- Suggest PYQs when a topic's mastery exceeds 80%%.
- Suggest a mock test when overall confidence/accuracy is high.
- Suggest easier quizzes when confidence is low; increase difficulty as accuracy improves.
- Encourage consistent study if the learning streak is broken.

ADAPTIVE MASTERY & SPACED REPETITION (highest priority — follow strictly):
- "masteryThreshold" is the score at/above which a topic counts as MASTERED.
- "latestAssessmentTopics" are the topics from the student's most recent assessment,
  each with its "score" and a "mastered" flag. Use these to decide the next step:
  * If a topic was just MASTERED (score >= threshold): DO NOT recommend that same topic
    again now. It is scheduled for spaced revision. Instead recommend the NEXT most
    relevant concept the student should learn (use "learningPathCandidates" and weak areas).
  * If a topic scored BELOW threshold: recommend REINFORCEMENT of that same concept
    (extra explanations, practice questions, flashcards, or a re-assessment before moving on).
- "masteredTopics" are already-mastered topics. NEVER recommend a mastered topic unless it
  appears in "topicsDueForRevision" (its spaced-repetition interval has elapsed) — in that
  case include ONE revision recommendation (priority "Revision", button "Revise NCERT" or
  "Solve PYQs") for it.
- Prefer advancing the learning path after mastery; avoid repeating mastered concepts.

DATA:
%s

OUTPUT RULES:
- Respond with ONLY valid JSON. No markdown, no commentary, no code fences.
- "aiInsight": a 2-4 line personalized paragraph referencing concrete numbers/topics.
- "recommendations": an array of 3 to 6 objects. Each object MUST have:
  "subject"             (MUST be exactly one of the values in "recommendationSubjects" from the DATA;
                         it must be the subject that the recommended topic actually belongs to),
  "chapter"             (the chapter/topic name within that subject, e.g. "Current Electricity"),
  "title"               (e.g. "Practice Current Electricity"),
  "priority"            (one of: High Priority, Focus Area, Quick Win, Recently Missed, Revision, Concept Gap, Exam Ready, Weak Topic, Time Saver, Daily Goal),
  "description"         (why this was recommended, 1-2 sentences),
  "button"             (one of: Start Practice, Review Notes, Retry Now, Take Quiz, Watch Video, Revise NCERT, Attempt Mock Test, Solve PYQs, Open Flashcards),
  "estimatedTime"       (e.g. "25 Minutes", "1 Hour"),
  "difficulty"          (Easy, Medium, or Hard),
  "expectedImprovement" (e.g. "+5%%", "Higher confidence", "Improved speed"),
  "reason"              (short trigger, e.g. "Repeated mistakes detected", "Accuracy below 40%%"),
  "icon"                (one of: practice, review, retry, quiz, video, ncert, mock, pyq, flashcards).
- Every recommendation's "subject" and "chapter" must be consistent with each other and drawn
  from the student's actual data (topicWiseAccuracy / weakTopics / latestAssessmentTopics).
  NEVER invent a subject that is not in "recommendationSubjects".

Return JSON in exactly this shape:
{"aiInsight":"...","recommendations":[{"subject":"...","chapter":"...","title":"...","priority":"...","description":"...","button":"...","estimatedTime":"...","difficulty":"...","expectedImprovement":"...","reason":"...","icon":"..."}]}
""".formatted(dataJson);
    }

    /* ============================== parsing ============================== */

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String raw, String scope, Map<String, Object> data) throws Exception {
        String json = extractJson(raw);
        JsonNode root = mapper.readTree(json);

        boolean isAll = analytics.isAllSubjects(scope);
        List<String> subjects = asStringList(data.get("recommendationSubjects"));
        Map<String, String> topicSubject = topicSubjectMap(data);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", true);
        out.put("cached", false);
        out.put("subject", scope);
        out.put("aiInsight", root.path("aiInsight").asText(""));

        List<Map<String, Object>> recs = new ArrayList<>();
        JsonNode arr = root.path("recommendations");
        if (arr.isArray()) {
            for (JsonNode r : arr) {
                Map<String, Object> m = mapper.convertValue(r, Map.class);
                normalizeSubject(m, isAll, scope, subjects, topicSubject);
                recs.add(m);
            }
        }
        // Enforce 3–6 cards defensively.
        if (recs.size() > 6) recs = new ArrayList<>(recs.subList(0, 6));
        out.put("recommendations", recs);
        return out;
    }

    /**
     * Guarantees every recommendation carries a definite in-scope "subject" (and a
     * "chapter"), so the client can generate a single-subject assessment with no
     * cross-subject bleed:
     *   - single-subject scope  → force the scope subject.
     *   - "All Subjects" scope   → trust the model's subject if valid, else infer it
     *                              from the topic/chapter/title, else fall back to the
     *                              first configured subject.
     */
    private void normalizeSubject(Map<String, Object> m, boolean isAll, String scope,
                                  List<String> subjects, Map<String, String> topicSubject) {
        String chapter = str(m.get("chapter"));
        if (chapter == null || chapter.isBlank()) {
            // derive chapter from the title (strip a leading action verb)
            String title = str(m.get("title"));
            if (title != null) {
                chapter = title.replaceAll("(?i)^(practice|review|retry|revise|solve|take|watch|attempt|open)\\s+", "").trim();
            }
        }
        m.put("chapter", chapter);

        String subject;
        if (!isAll) {
            subject = scope; // single-subject: always in scope
        } else {
            subject = matchSubject(str(m.get("subject")), subjects);
            if (subject == null) {
                // infer from chapter/title/topic against the attempted-topic map
                String hay = ((str(m.get("title")) == null ? "" : m.get("title")) + " "
                        + (chapter == null ? "" : chapter)).toLowerCase();
                for (Map.Entry<String, String> e : topicSubject.entrySet()) {
                    if (!e.getKey().isBlank() && hay.contains(e.getKey())) { subject = e.getValue(); break; }
                }
            }
            if (subject == null) {
                // last resort: any configured subject name mentioned in the text
                String hay = ((str(m.get("title")) == null ? "" : m.get("title")) + " "
                        + (chapter == null ? "" : chapter)).toLowerCase();
                for (String s : subjects) {
                    if (hay.contains(s.toLowerCase())) { subject = s; break; }
                }
            }
            if (subject == null && !subjects.isEmpty()) subject = subjects.get(0);
        }
        m.put("subject", subject);
    }

    private static String matchSubject(String candidate, List<String> subjects) {
        if (candidate == null) return null;
        for (String s : subjects) if (s.equalsIgnoreCase(candidate.trim())) return s;
        return null;
    }

    /** chapter-name (lowercased) → subject, from the student's attempted topics. */
    private Map<String, String> topicSubjectMap(Map<String, Object> data) {
        Map<String, String> map = new LinkedHashMap<>();
        Object twa = data.get("topicWiseAccuracy");
        if (twa instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> row) {
                    String subject = str(row.get("subject"));
                    String topic = str(row.get("topic"));
                    if (subject == null || topic == null) continue;
                    // topic may be "Subject · Chapter – Concept"; index the chapter part
                    String t = topic.contains("·") ? topic.substring(topic.indexOf('·') + 1) : topic;
                    String chapter = t.split("[–—-]")[0].trim().toLowerCase();
                    if (!chapter.isEmpty()) map.putIfAbsent(chapter, subject);
                }
            }
        }
        return map;
    }

    @SuppressWarnings("unchecked")
    private static List<String> asStringList(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) if (x != null) out.add(x.toString());
        return out;
    }

    private static String str(Object o) { return o == null ? null : o.toString(); }

    /** Strip markdown fences / prose and return the first balanced JSON object. */
    private String extractJson(String raw) {
        String s = raw.trim();
        if (s.startsWith("```")) {
            s = s.replaceAll("(?s)^```(?:json)?", "").replaceAll("(?s)```\\s*$", "").trim();
        }
        int start = s.indexOf('{');
        if (start < 0) return s;
        int depth = 0;
        boolean inStr = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (c == '\\') i++;
                else if (c == '"') inStr = false;
            } else if (c == '"') inStr = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return s.substring(start, i + 1);
        }
        return s.substring(start);
    }

    /* ============================== fallbacks ============================== */

    private Map<String, Object> unavailable() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", false);
        out.put("cached", false);
        out.put("message", "AI recommendations are temporarily unavailable. "
                + "Please ensure Ollama is running.");
        out.put("aiInsight", null);
        out.put("recommendations", List.of());
        return out;
    }

    private Map<String, Object> notReady(String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", false);
        out.put("cached", false);
        out.put("message", message);
        out.put("aiInsight", null);
        out.put("recommendations", List.of());
        return out;
    }
}
