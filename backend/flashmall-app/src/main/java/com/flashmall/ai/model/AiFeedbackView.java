package com.flashmall.ai.model;

import java.time.LocalDateTime;

public record AiFeedbackView(
        Long messageId,
        String rating,
        String reason,
        String comment,
        LocalDateTime updatedAt) {
}
