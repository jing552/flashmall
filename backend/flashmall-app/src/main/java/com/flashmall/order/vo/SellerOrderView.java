package com.flashmall.order.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record SellerOrderView(
        Long id,
        String subOrderNo,
        Long orderId,
        String orderNo,
        String status,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal ownAmount,
        BigDecimal refundedAmount,
        BigDecimal netAmount,
        int ownQuantity,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        LocalDateTime createdAt,
        LocalDateTime paidAt,
        LocalDateTime shippedAt,
        String logisticsCompany,
        String logisticsNo,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        List<SellerOrderItemView> items) {
}
