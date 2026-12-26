package com.flashmall.coupon.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CheckoutCouponView(
        Long userCouponId,
        Long couponId,
        String name,
        BigDecimal thresholdAmount,
        BigDecimal discountAmount,
        LocalDateTime validEnd,
        boolean usable,
        boolean stackable,
        String scopeType,
        Long scopeId,
        String scopeName,
        boolean excludeSeckill,
        BigDecimal eligibleAmount,
        BigDecimal estimatedDiscount,
        String unusableReason) {
}
