package com.flashmall.ai.model;

import java.time.LocalDateTime;

public record AiConversation(
        Long id,
        String conversationNo,
        Long userId,
        String title,
        String provider,
        String model,
        String contextSummary,
        Long compactBeforeMessageId,
        LocalDateTime summaryUpdatedAt,
        LocalDateTime lastMessageAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
