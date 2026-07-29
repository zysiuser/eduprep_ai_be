package com.company.be.controller;

import com.company.be.service.InsightService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Receives a completed assessment, computes the student's insights and stores them.
 * NOTE: currently public for the UI (dev) — secure to the authenticated user before deployment.
 */
@RestController
@RequestMapping("/api/assessments")
@Tag(name = "Assessments", description = "Submit a completed assessment to generate the student's insights")
public class AssessmentController {

    private final InsightService insightService;

    public AssessmentController(InsightService insightService) {
        this.insightService = insightService;
    }

    @PostMapping("/submit")
    @Operation(summary = "Submit answers; computes and persists the student's insights, returns the score summary")
    public ResponseEntity<Map<String, Object>> submit(@RequestBody Map<String, Object> payload) {
        return ResponseEntity.ok(insightService.saveAssessment(payload));
    }
}
