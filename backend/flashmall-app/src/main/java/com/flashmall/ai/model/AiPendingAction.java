package com.flashmall.ai.model;

import java.time.LocalDateTime;

public record AiPendingAction(
        Long id,
        String actionNo,
        Long userId,
        Long conversationId,
        Long messageId,
        String replyId,
        String toolCallsJson,
        String previewJson,
        String status,
        String idempotencyKey,
        String resultJson,
        String errorMessage,
        LocalDateTime expiresAt,
        LocalDateTime executedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String EXECUTED = "EXECUTED";
    public static final String REJECTED = "REJECTED";
    public static final String EXPIRED = "EXPIRED";
    public static final String FAILED = "FAILED";
}
