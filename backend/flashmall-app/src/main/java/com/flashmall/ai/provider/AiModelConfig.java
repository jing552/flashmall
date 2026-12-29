package com.flashmall.ai.provider;

public record AiModelConfig(
        String provider,
        String baseUrl,
        String apiKey,
        String model,
        int contextWindowTokens,
        int maxOutputTokens) {
}
