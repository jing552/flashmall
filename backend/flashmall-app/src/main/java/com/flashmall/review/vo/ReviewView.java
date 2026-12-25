package com.flashmall.review.vo;

import java.time.LocalDateTime;

public record ReviewView(
        Long id,
        Long orderId,
        Long orderItemId,
        Long productId,
        String productName,
        Long userId,
        String username,
        String nickname,
        int rating,
        String content,
        LocalDateTime createdAt,
        String replyContent,
        LocalDateTime repliedAt) {
}
