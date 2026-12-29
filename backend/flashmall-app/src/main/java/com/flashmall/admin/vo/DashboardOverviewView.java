package com.flashmall.admin.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record DashboardOverviewView(
        LocalDateTime generatedAt,
        long totalUsers,
        long newUsersToday,
        long totalProducts,
        long onSaleProducts,
        long outOfStockProducts,
        long lowStockProducts,
        long totalOrders,
        long todayOrders,
        long pendingPaymentOrders,
        long waitingShipOrders,
        long shippedOrders,
        long completedOrders,
        long cancelledOrders,
        BigDecimal totalSalesAmount,
        BigDecimal todaySalesAmount,
        long totalReviews,
        long repliedReviews,
        long pendingReplyReviews,
        BigDecimal averageRating,
        List<DailySalesPointView> salesTrend,
        List<TopProductView> topProducts,
        long todayReturnApplications,
        long pendingReturns,
        long completedReturns,
        BigDecimal totalRefundAmount,
        BigDecimal todayRefundAmount,
        BigDecimal returnRate,
        List<DailyRefundPointView> refundTrend) {
}
