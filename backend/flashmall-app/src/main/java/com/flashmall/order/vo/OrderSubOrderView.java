package com.flashmall.order.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderSubOrderView(
        Long id,
        String subOrderNo,
        Long shopId,
        String shopName,
        String status,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal totalAmount,
        BigDecimal refundedAmount,
        LocalDateTime paidAt,
        LocalDateTime shippedAt,
        LocalDateTime receivedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        List<OrderItemView> items) {
}
