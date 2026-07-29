package com.company.be.dto;

import java.util.Map;

public class TutorSessionRequest {
    private String subject;
    private String topic;
    private String question;
    private Map<String, String> options;
    private String correctAnswer;
    private String correctAnswerText;
    private String learnerAnswer;
    private String learnerAnswerText;
    private String correctExplanation;
    private String incorrectExplanation;

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }

    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }

    public Map<String, String> getOptions() { return options; }
    public void setOptions(Map<String, String> options) { this.options = options; }

    public String getCorrectAnswer() { return correctAnswer; }
    public void setCorrectAnswer(String correctAnswer) { this.correctAnswer = correctAnswer; }

    public String getCorrectAnswerText() { return correctAnswerText; }
    public void setCorrectAnswerText(String correctAnswerText) { this.correctAnswerText = correctAnswerText; }

    public String getLearnerAnswer() { return learnerAnswer; }
    public void setLearnerAnswer(String learnerAnswer) { this.learnerAnswer = learnerAnswer; }

    public String getLearnerAnswerText() { return learnerAnswerText; }
    public void setLearnerAnswerText(String learnerAnswerText) { this.learnerAnswerText = learnerAnswerText; }

    public String getCorrectExplanation() { return correctExplanation; }
    public void setCorrectExplanation(String correctExplanation) { this.correctExplanation = correctExplanation; }

    public String getIncorrectExplanation() { return incorrectExplanation; }
    public void setIncorrectExplanation(String incorrectExplanation) { this.incorrectExplanation = incorrectExplanation; }
}
