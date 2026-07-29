package com.company.be.dto;

import com.company.be.entity.Topic;

public class TopicDto {

    private Long id;
    private String subject;
    private String name;
    private String description;
    private String difficultyLevel;
    private Integer totalMcqs;
    private Integer videosAvailable;
    private String videoUrl;

    public TopicDto() {
    }

    public TopicDto(Long id, String subject, String name, String description,
                     String difficultyLevel, Integer totalMcqs, Integer videosAvailable, String videoUrl) {
        this.id = id;
        this.subject = subject;
        this.name = name;
        this.description = description;
        this.difficultyLevel = difficultyLevel;
        this.totalMcqs = totalMcqs;
        this.videosAvailable = videosAvailable;
        this.videoUrl = videoUrl;
    }

    public static TopicDto from(Topic topic) {
        // Expose the streaming API endpoint, not the raw filename stored in the DB —
        // the actual video file is not web-accessible except through that endpoint.
        String streamUrl = (topic.getVideoUrl() != null && !topic.getVideoUrl().isBlank())
                ? "/api/topics/" + topic.getId() + "/video"
                : null;
        return new TopicDto(
                topic.getId(),
                topic.getSubject() != null ? topic.getSubject().name() : null,
                topic.getName(),
                topic.getDescription(),
                topic.getDifficultyLevel() != null ? topic.getDifficultyLevel().name() : null,
                topic.getTotalMcqs(),
                topic.getVideosAvailable(),
                streamUrl
        );
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getDifficultyLevel() {
        return difficultyLevel;
    }

    public void setDifficultyLevel(String difficultyLevel) {
        this.difficultyLevel = difficultyLevel;
    }

    public Integer getTotalMcqs() {
        return totalMcqs;
    }

    public void setTotalMcqs(Integer totalMcqs) {
        this.totalMcqs = totalMcqs;
    }

    public Integer getVideosAvailable() {
        return videosAvailable;
    }

    public void setVideosAvailable(Integer videosAvailable) {
        this.videosAvailable = videosAvailable;
    }

    public String getVideoUrl() {
        return videoUrl;
    }

    public void setVideoUrl(String videoUrl) {
        this.videoUrl = videoUrl;
    }
}
