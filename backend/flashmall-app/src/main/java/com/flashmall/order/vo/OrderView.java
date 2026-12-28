package com.flashmall.order.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderView(
        Long id,
        String orderNo,
        Long userId,
        String username,
        String status,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal totalAmount,
        String couponName,
        Long userCouponId,
        Long seckillActivityId,
        String seckillName,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        LocalDateTime createdAt,
        LocalDateTime paidAt,
        LocalDateTime shippedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        String cancelReason,
        List<OrderItemView> items,
        List<OrderCouponView> coupons,
        List<OrderSubOrderView> subOrders,
        BigDecimal refundedAmount) {
}
