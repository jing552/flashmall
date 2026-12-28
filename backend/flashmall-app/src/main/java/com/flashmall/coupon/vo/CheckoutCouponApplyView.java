package com.flashmall.coupon.vo;

import java.math.BigDecimal;

public record CheckoutCouponApplyView(
        Long userCouponId,
        Long couponId,
        String couponName,
        BigDecimal discountAmount,
        Long shopId,
        String shopName) {
}
