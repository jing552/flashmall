package com.flashmall.order.vo;

import java.math.BigDecimal;

public record OrderCouponView(
        Long userCouponId,
        Long couponId,
        String couponName,
        BigDecimal discountAmount) {
}
