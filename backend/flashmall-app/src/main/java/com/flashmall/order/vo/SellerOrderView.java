package com.flashmall.order.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record SellerOrderView(
        Long id,
        String orderNo,
        String status,
        BigDecimal ownAmount,
        int ownQuantity,
        LocalDateTime createdAt,
        LocalDateTime paidAt,
        LocalDateTime shippedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        List<SellerOrderItemView> items) {
}
