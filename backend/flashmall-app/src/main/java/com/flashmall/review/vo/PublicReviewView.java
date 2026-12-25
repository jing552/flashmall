package com.flashmall.review.vo;

import java.time.LocalDateTime;

public record PublicReviewView(
        Long id,
        Long productId,
        String nickname,
        int rating,
        String content,
        LocalDateTime createdAt,
        String replyContent,
        LocalDateTime repliedAt) {
}
