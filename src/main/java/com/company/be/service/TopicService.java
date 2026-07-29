package com.company.be.service;

import com.company.be.dto.TopicDto;
import com.company.be.entity.Subject;
import com.company.be.entity.Topic;
import com.company.be.exception.ResourceNotFoundException;
import com.company.be.repository.TopicRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

@Service
public class TopicService {

    private static final Logger log = LoggerFactory.getLogger(TopicService.class);

    // Videos live outside src/main/resources/static so they are NOT web-accessible
    // as plain static files — every request must go through this service, which
    // looks the topic up in the DB first and only then reads/chunks the file.
    private static final String VIDEO_CLASSPATH_DIR = "videos/";
    private static final long DEFAULT_CHUNK_SIZE = 1024 * 1024L; // 1 MB
    private static final long MIN_CHUNK_SIZE = 64 * 1024L;       // 64 KB floor
    private static final long MAX_CHUNK_SIZE = 8 * 1024 * 1024L; // 8 MB ceiling

    private final TopicRepository topicRepository;

    public TopicService(TopicRepository topicRepository) {
        this.topicRepository = topicRepository;
    }

    public List<String> getSubjects() {
        return Arrays.stream(Subject.values()).map(Enum::name).toList();
    }

    public List<TopicDto> getTopicsBySubject(Subject subject) {
        return topicRepository.findBySubjectOrderByNameAsc(subject).stream()
                .map(TopicDto::from)
                .toList();
    }

    /**
     * Streams a topic's video in chunks. Metadata (does this topic have a video,
     * and which file) comes from the DB; the file itself is only ever read one
     * chunk at a time — never loaded into memory whole. chunkSizeKb is caller-supplied
     * (the "Explore Topic" click passes it explicitly) and clamped to a safe range.
     */
    public ResponseEntity<ResourceRegion> streamVideo(Long topicId, long chunkSizeKb, HttpHeaders requestHeaders) throws IOException {
        log.info(">>> [1] API called: GET /api/topics/{}/video (chunkSizeKb={})", topicId, chunkSizeKb);

        Topic topic = topicRepository.findById(topicId)
                .orElseThrow(() -> new ResourceNotFoundException("Topic not found: " + topicId));
        log.info(">>> [2] DB lookup done: topic='{}' videoFile='{}'", topic.getName(), topic.getVideoUrl());

        if (topic.getVideoUrl() == null || topic.getVideoUrl().isBlank()) {
            throw new ResourceNotFoundException("No video available for topic: " + topicId);
        }

        Resource video = new ClassPathResource(VIDEO_CLASSPATH_DIR + topic.getVideoUrl());
        if (!video.exists()) {
            throw new ResourceNotFoundException("Video file missing for topic: " + topicId);
        }

        long chunkSize = clampChunkSize(chunkSizeKb);
        long contentLength = video.contentLength();
        List<HttpRange> ranges = requestHeaders.getRange();

        ResourceRegion region = ranges.isEmpty()
                ? new ResourceRegion(video, 0, Math.min(chunkSize, contentLength))
                : toChunkedRegion(ranges.get(0), video, contentLength, chunkSize);

        long pct = Math.round((region.getPosition() + region.getCount()) * 100.0 / contentLength);
        log.info(">>> [3] Chunk built: bytes {}-{} of {} ({} KB slice, {}% of file reached) — {}",
                region.getPosition(), region.getPosition() + region.getCount() - 1, contentLength,
                region.getCount() / 1024, pct, ranges.isEmpty() ? "no Range header (first hit)" : "Range: " + requestHeaders.getFirst(HttpHeaders.RANGE));

        MediaType mediaType = MediaTypeFactory.getMediaType(video).orElse(MediaType.APPLICATION_OCTET_STREAM);

        log.info(">>> [4] Responding {} — streaming that slice back to the <video> element now\n",
                ranges.isEmpty() ? "200 OK" : "206 PARTIAL_CONTENT");

        return ResponseEntity.status(ranges.isEmpty() ? HttpStatus.OK : HttpStatus.PARTIAL_CONTENT)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .contentType(mediaType)
                .body(region);
    }

    private long clampChunkSize(long chunkSizeKb) {
        long requestedBytes = chunkSizeKb > 0 ? chunkSizeKb * 1024 : DEFAULT_CHUNK_SIZE;
        return Math.max(MIN_CHUNK_SIZE, Math.min(MAX_CHUNK_SIZE, requestedBytes));
    }

    private ResourceRegion toChunkedRegion(HttpRange range, Resource video, long contentLength, long chunkSize) {
        long start = range.getRangeStart(contentLength);
        long end = range.getRangeEnd(contentLength);
        long chunkLength = Math.min(chunkSize, end - start + 1);
        return new ResourceRegion(video, start, chunkLength);
    }
}
