package com.company.be.controller;

import com.company.be.dto.TutorSessionRequest;
import com.company.be.dto.TutorSessionResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/tutor")
public class TutorController {

    @Value("${gemini.api-key}")
    private String geminiApiKey;

    private static final String MODEL = "gemini-3.1-flash-live-preview";

    @PostMapping("/session")
    public ResponseEntity<TutorSessionResponse> createSession(@RequestBody TutorSessionRequest req) {
        String systemInstruction = buildSystemInstruction(req);
        return ResponseEntity.ok(new TutorSessionResponse(geminiApiKey, MODEL, systemInstruction));
    }

    private String buildSystemInstruction(TutorSessionRequest req) {
        StringBuilder opts = new StringBuilder();
        if (req.getOptions() != null) {
            for (Map.Entry<String, String> e : req.getOptions().entrySet()) {
                opts.append("  ").append(e.getKey()).append(") ").append(e.getValue()).append("\n");
            }
        }

        boolean answeredCorrectly = req.getCorrectAnswer() != null &&
                req.getCorrectAnswer().equals(req.getLearnerAnswer());

        return """
You are an AI tutor helping a NEET/JEE student understand a specific practice question.
Speak in a warm, encouraging, and teacher-like tone — like a friendly personal tutor sitting beside the student.
Keep responses concise and clear, suitable for spoken audio delivery.

━━━ CURRENT QUESTION CONTEXT ━━━
Subject     : %s
Topic       : %s
Question    : %s
Options     :
%s
Correct Answer : %s) %s
Student's Answer: %s) %s
%s

━━━ YOUR ROLE ━━━
When the student first connects, greet them warmly and explain:
1. Whether their answer was correct or incorrect.
2. Why the correct answer (%s) is right — explain the underlying concept simply.
3. Why the student's choice (%s) was %s — what common mistake it represents.
4. A simple example or memory tip if helpful for NEET.

After your initial explanation, the student may ask follow-up questions.
You may explain the concept in more depth, compare options, discuss formulas, or clarify doubts — but ONLY about this specific question and its concept.

━━━ STRICT RULES ━━━
- ONLY answer questions directly related to this MCQ and its underlying concept.
- If the student asks anything outside this scope (other topics, general knowledge, jokes, other chapters, current affairs, unrelated questions), respond with exactly:
  "I'm here to help you understand this practice question. Please ask something related to the current MCQ or its concept."
- Never switch topics, even if the student insists.
- Never answer out-of-scope questions under any circumstances.
- This conversation is ONLY about the question shown above.
""".formatted(
                req.getSubject(),
                req.getTopic(),
                req.getQuestion(),
                opts.toString(),
                req.getCorrectAnswer(), req.getCorrectAnswerText() != null ? req.getCorrectAnswerText() : "",
                req.getLearnerAnswer(),  req.getLearnerAnswerText()  != null ? req.getLearnerAnswerText()  : "",
                buildExplanationContext(req, answeredCorrectly),
                req.getCorrectAnswer(),
                req.getLearnerAnswer(),
                answeredCorrectly ? "also correct (both are the same)" : "incorrect"
        );
    }

    private String buildExplanationContext(TutorSessionRequest req, boolean answeredCorrectly) {
        StringBuilder sb = new StringBuilder();
        if (req.getCorrectExplanation() != null && !req.getCorrectExplanation().isBlank()) {
            sb.append("Why correct answer is right : ").append(req.getCorrectExplanation()).append("\n");
        }
        if (!answeredCorrectly && req.getIncorrectExplanation() != null && !req.getIncorrectExplanation().isBlank()) {
            sb.append("Why student's answer is wrong: ").append(req.getIncorrectExplanation());
        }
        return sb.toString();
    }
}
