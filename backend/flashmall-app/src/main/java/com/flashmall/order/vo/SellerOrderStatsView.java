package com.flashmall.order.vo;

import java.math.BigDecimal;

public record SellerOrderStatsView(
        long totalOrders,
        long pendingPaymentOrders,
        long pendingShipmentOrders,
        long shippedOrders,
        long completedOrders,
        long cancelledOrders,
        BigDecimal totalSalesAmount,
        BigDecimal todaySalesAmount,
        BigDecimal refundAmount,
        BigDecimal refundRate) {
}
