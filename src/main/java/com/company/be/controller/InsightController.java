package com.company.be.controller;

import com.company.be.service.InsightService;
import com.company.be.service.RecommendationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Per-student learning insights, filtered by subject.
 * GET /api/insights/{userId}?subject=Biology
 */
@RestController
@RequestMapping("/api/insights")
@Tag(name = "Insights", description = "Per-student learning insights filtered by subject")
public class InsightController {

    private final InsightService insightService;
    private final RecommendationService recommendationService;

    public InsightController(InsightService insightService,
                             RecommendationService recommendationService) {
        this.insightService = insightService;
        this.recommendationService = recommendationService;
    }

    @GetMapping("/{userId}")
    @Operation(summary = "Get a student's insights for a specific subject; returns hasData=false if none")
    public ResponseEntity<Map<String, Object>> getInsights(
            @PathVariable long userId,
            @RequestParam(required = false, defaultValue = "Biology") String subject) {
        return ResponseEntity.ok(insightService.getForUser(userId, subject));
    }

    /**
     * AI-generated "Recommended Next Steps" (Ollama). Supports "All Subjects" or a
     * specific subject. Pass refresh=true to bypass the 12h cache (e.g. after a new
     * quiz/assessment, practising a topic, or switching subject).
     */
    @GetMapping("/{userId}/recommendations")
    @Operation(summary = "AI-generated recommended next steps for a student (local Ollama)")
    public ResponseEntity<Map<String, Object>> getRecommendations(
            @PathVariable long userId,
            @RequestParam(required = false, defaultValue = "Biology") String subject,
            @RequestParam(required = false) String studentName,
            @RequestParam(required = false, defaultValue = "false") boolean refresh) {
        return ResponseEntity.ok(
                recommendationService.getRecommendations(userId, subject, studentName, refresh));
    }
}