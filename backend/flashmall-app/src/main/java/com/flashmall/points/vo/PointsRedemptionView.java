package com.flashmall.points.vo;

import java.time.LocalDateTime;

public record PointsRedemptionView(
        Long id,
        Long rewardId,
        String rewardName,
        String rewardType,
        int pointsCost,
        String status,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        LocalDateTime shippedAt,
        LocalDateTime createdAt) {
}
