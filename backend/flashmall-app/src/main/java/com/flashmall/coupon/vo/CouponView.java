package com.flashmall.coupon.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CouponView(
        Long id,
        String name,
        BigDecimal thresholdAmount,
        BigDecimal discountAmount,
        String description,
        LocalDateTime claimStart,
        LocalDateTime claimEnd,
        LocalDateTime validStart,
        LocalDateTime validEnd,
        boolean claimed,
        String claimState,
        String scopeType,
        Long scopeId,
        String scopeName,
        boolean stackable,
        boolean excludeSeckill) {
}
