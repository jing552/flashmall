package com.flashmall.ai.knowledge;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.ai.knowledge")
public record AiKnowledgeProperties(
        Boolean enabled,
        String embeddingProvider,
        Integer embeddingDimensions,
        Integer topK,
        Double minScore,
        Integer chunkSize,
        Integer chunkOverlap,
        Integer maxSnippetChars,
        String embeddingModel,
        String embeddingBaseUrl,
        String embeddingApiKey,
        Integer embeddingTimeoutSeconds) {

    public AiKnowledgeProperties {
        if (enabled == null) {
            enabled = true;
        }
        if (embeddingProvider == null || embeddingProvider.isBlank()) {
            embeddingProvider = "mock";
        }
        if (embeddingDimensions == null || embeddingDimensions <= 0) {
            embeddingDimensions = 512;
        }
        if (topK == null || topK <= 0) {
            topK = 5;
        }
        if (minScore == null || minScore < 0) {
            minScore = 0.08;
        }
        if (chunkSize == null || chunkSize < 50) {
            chunkSize = 400;
        }
        if (chunkOverlap == null || chunkOverlap < 0 || chunkOverlap >= chunkSize) {
            chunkOverlap = Math.min(60, chunkSize / 4);
        }
        if (maxSnippetChars == null || maxSnippetChars <= 0) {
            maxSnippetChars = 600;
        }
        if (embeddingModel == null || embeddingModel.isBlank()) {
            embeddingModel = "text-embedding-v4";
        }
        if (embeddingBaseUrl == null) {
            embeddingBaseUrl = "";
        }
        if (embeddingApiKey == null) {
            embeddingApiKey = "";
        }
        if (embeddingTimeoutSeconds == null || embeddingTimeoutSeconds <= 0) {
            embeddingTimeoutSeconds = 20;
        }
    }
}
