package com.flashmall.ai.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;

public record AiMessageView(
        Long id,
        String role,
        String messageType,
        String content,
        JsonNode metadata,
        AiActionView action,
        LocalDateTime createdAt,
        AiFeedbackView feedback) {
}
