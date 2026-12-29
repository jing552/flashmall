package com.flashmall.ai.model;

import java.time.LocalDateTime;

public record AiConversationView(
        String conversationNo,
        String title,
        LocalDateTime lastMessageAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
