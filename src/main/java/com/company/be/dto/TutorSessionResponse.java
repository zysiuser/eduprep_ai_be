package com.company.be.dto;

public class TutorSessionResponse {
    private String apiKey;
    private String model;
    private String systemInstruction;

    public TutorSessionResponse(String apiKey, String model, String systemInstruction) {
        this.apiKey = apiKey;
        this.model = model;
        this.systemInstruction = systemInstruction;
    }

    public String getApiKey() { return apiKey; }
    public String getModel() { return model; }
    public String getSystemInstruction() { return systemInstruction; }
}
