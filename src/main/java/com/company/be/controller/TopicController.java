package com.company.be.controller;

import com.company.be.dto.TopicDto;
import com.company.be.entity.Subject;
import com.company.be.service.TopicService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * Subject-wise topic catalog (Chemistry/Physics/Biology), each with a
 * difficulty level and MCQ/video counts for the Topics tab.
 */
@RestController
@RequestMapping("/api/topics")
@Tag(name = "Topics", description = "Subject-wise topic catalog")
public class TopicController {

    private final TopicService topicService;

    public TopicController(TopicService topicService) {
        this.topicService = topicService;
    }

    @GetMapping("/subjects")
    @Operation(summary = "List available subjects")
    public ResponseEntity<List<String>> getSubjects() {
        return ResponseEntity.ok(topicService.getSubjects());
    }

    @GetMapping("/subject/{subject}")
    @Operation(summary = "List topics for a subject (CHEMISTRY, PHYSICS, BIOLOGY)")
    public ResponseEntity<List<TopicDto>> getTopicsBySubject(@PathVariable Subject subject) {
        return ResponseEntity.ok(topicService.getTopicsBySubject(subject));
    }

    @GetMapping("/{id}/video")
    @Operation(summary = "Stream a topic's video in chunks (honors Range headers for seeking)",
            description = "chunkSizeKb controls how large each delivered chunk is (default 1024 KB = 1 MB)")
    public ResponseEntity<ResourceRegion> streamVideo(
            @PathVariable Long id,
            @RequestParam(name = "chunkSizeKb", required = false, defaultValue = "1024") long chunkSizeKb,
            @RequestHeader HttpHeaders headers) throws IOException {
        return topicService.streamVideo(id, chunkSizeKb, headers);
    }
}
