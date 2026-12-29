package com.flashmall.ai.model;

import java.time.LocalDateTime;

public record AiMessage(
        Long id,
        Long conversationId,
        Long userId,
        String role,
        String messageType,
        String content,
        String metadata,
        String traceId,
        LocalDateTime createdAt) {
}
