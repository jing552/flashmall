package com.flashmall.points.vo;

import java.time.LocalDateTime;

public record AdminPointsRewardView(
        Long id,
        String name,
        String rewardType,
        Long couponId,
        Long productId,
        String targetName,
        String description,
        String imageUrl,
        int pointsCost,
        int stock,
        int exchangedCount,
        int perUserLimit,
        String limitPeriod,
        int sortOrder,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
