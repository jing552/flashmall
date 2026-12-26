package com.flashmall.coupon.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record UserCouponView(
        Long id,
        Long couponId,
        String name,
        BigDecimal thresholdAmount,
        BigDecimal discountAmount,
        String description,
        String status,
        LocalDateTime validStart,
        LocalDateTime validEnd,
        LocalDateTime claimedAt,
        LocalDateTime usedAt,
        String scopeType,
        Long scopeId,
        String scopeName,
        boolean stackable,
        boolean excludeSeckill) {
}
