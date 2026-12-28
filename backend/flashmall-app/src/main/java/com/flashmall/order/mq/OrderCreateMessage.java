package com.flashmall.order.mq;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderCreateMessage(
        String orderNo,
        Long userId,
        List<OrderCreateItem> items,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal totalAmount,
        String couponName,
        Long userCouponId,
        List<OrderCreateCoupon> coupons,
        Long seckillActivityId,
        String seckillName,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        LocalDateTime createdAt,
        String idempotencyKey,
        String idempotencyToken,
        List<OrderCreateShopDiscount> shopDiscounts) {
}
