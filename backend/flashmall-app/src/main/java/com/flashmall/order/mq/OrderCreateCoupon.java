package com.flashmall.order.mq;

import java.math.BigDecimal;

public record OrderCreateCoupon(
        Long userCouponId,
        Long couponId,
        String couponName,
        BigDecimal discountAmount) {
}
