package com.flashmall.points.vo;

import java.time.LocalDateTime;

public record AdminPointsRedemptionView(
        Long id,
        Long userId,
        String username,
        Long rewardId,
        String rewardName,
        String rewardType,
        Long productId,
        Long couponId,
        Long userCouponId,
        int pointsCost,
        String status,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        LocalDateTime shippedAt,
        LocalDateTime createdAt) {
}
