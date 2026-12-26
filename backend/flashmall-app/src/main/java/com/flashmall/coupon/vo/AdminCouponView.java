package com.flashmall.coupon.vo;

import com.flashmall.coupon.entity.Coupon;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AdminCouponView(
        Long id,
        String name,
        BigDecimal thresholdAmount,
        BigDecimal discountAmount,
        String scopeType,
        Long scopeId,
        String scopeName,
        boolean stackable,
        boolean excludeSeckill,
        Integer totalQuantity,
        Integer claimedCount,
        long usedCount,
        LocalDateTime claimStart,
        LocalDateTime claimEnd,
        LocalDateTime validStart,
        LocalDateTime validEnd,
        String description,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static AdminCouponView from(Coupon coupon, long usedCount, String scopeName) {
        return new AdminCouponView(
                coupon.getId(),
                coupon.getName(),
                coupon.getThresholdAmount(),
                coupon.getDiscountAmount(),
                coupon.getScopeType() == null ? "ALL" : coupon.getScopeType(),
                coupon.getScopeId(),
                scopeName,
                Boolean.TRUE.equals(coupon.getStackable()),
                Boolean.TRUE.equals(coupon.getExcludeSeckill()),
                coupon.getTotalQuantity(),
                coupon.getClaimedCount(),
                usedCount,
                coupon.getClaimStart(),
                coupon.getClaimEnd(),
                coupon.getValidStart(),
                coupon.getValidEnd(),
                coupon.getDescription(),
                coupon.getStatus(),
                coupon.getCreatedAt(),
                coupon.getUpdatedAt());
    }
}
