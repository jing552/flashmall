package com.flashmall.admin.service;

import com.flashmall.admin.mapper.AdminDashboardMapper;
import com.flashmall.admin.vo.DailyRefundPointView;
import com.flashmall.admin.vo.DailySalesPointView;
import com.flashmall.admin.vo.DashboardOverviewView;
import com.flashmall.admin.vo.TopProductView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminDashboardService {

    private static final int LOW_STOCK_THRESHOLD = 10;
    private static final int TREND_DAYS = 7;
    private static final int TOP_PRODUCT_LIMIT = 5;

    private final AdminDashboardMapper dashboardMapper;

    public AdminDashboardService(AdminDashboardMapper dashboardMapper) {
        this.dashboardMapper = dashboardMapper;
    }

    @Transactional(readOnly = true)
    public DashboardOverviewView overview() {
        LocalDate today = LocalDate.now();
        LocalDateTime todayStart = today.atStartOfDay();
        LocalDateTime tomorrowStart = today.plusDays(1).atStartOfDay();
        LocalDateTime trendStart = today.minusDays(TREND_DAYS - 1L).atStartOfDay();

        Map<String, Long> statusCounts = new HashMap<>();
        for (AdminDashboardMapper.OrderStatusCountRow row : dashboardMapper.orderStatusCounts()) {
            statusCounts.put(row.getStatus(), row.getTotal());
        }

        long totalReviews = dashboardMapper.countReviews();
        long repliedReviews = dashboardMapper.countRepliedReviews();
        BigDecimal averageRating = dashboardMapper.averageRating();
        if (averageRating == null) {
            averageRating = BigDecimal.ZERO;
        }
        averageRating = averageRating.setScale(2, RoundingMode.HALF_UP);

        Map<String, AdminDashboardMapper.DailySalesRow> salesByDate = dashboardMapper
                .dailySales(trendStart, tomorrowStart).stream()
                .collect(Collectors.toMap(AdminDashboardMapper.DailySalesRow::getSaleDate,
                        Function.identity(), (first, second) -> first));
        List<DailySalesPointView> salesTrend = new ArrayList<>(TREND_DAYS);
        for (int offset = TREND_DAYS - 1; offset >= 0; offset--) {
            String day = today.minusDays(offset).toString();
            AdminDashboardMapper.DailySalesRow row = salesByDate.get(day);
            salesTrend.add(new DailySalesPointView(
                    day,
                    row == null ? 0L : row.getOrderCount(),
                    normalizeAmount(row == null ? null : row.getSalesAmount())));
        }

        List<TopProductView> topProducts = dashboardMapper.topProducts(TOP_PRODUCT_LIMIT).stream()
                .map(row -> new TopProductView(
                        row.getProductId(),
                        row.getName(),
                        normalizeAmount(row.getPrice()),
                        row.getSalesCount(),
                        row.getStock(),
                        row.getStatus()))
                .toList();

        Map<String, AdminDashboardMapper.DailyRefundRow> refundsByDate = dashboardMapper
                .dailyRefunds(trendStart, tomorrowStart).stream()
                .collect(Collectors.toMap(AdminDashboardMapper.DailyRefundRow::getRefundDate,
                        Function.identity(), (first, second) -> first));
        List<DailyRefundPointView> refundTrend = new ArrayList<>(TREND_DAYS);
        for (int offset = TREND_DAYS - 1; offset >= 0; offset--) {
            String day = today.minusDays(offset).toString();
            AdminDashboardMapper.DailyRefundRow row = refundsByDate.get(day);
            refundTrend.add(new DailyRefundPointView(
                    day,
                    row == null ? 0L : row.getRefundCount(),
                    normalizeAmount(row == null ? null : row.getRefundAmount())));
        }
        long paidOrders = dashboardMapper.countPaidOrders();
        long returnedOrders = dashboardMapper.countOrdersWithCompletedReturn();
        BigDecimal returnRate = paidOrders <= 0 ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(returnedOrders).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(paidOrders), 2, RoundingMode.HALF_UP);

        long totalOrders = statusCounts.values().stream().mapToLong(Long::longValue).sum();
        return new DashboardOverviewView(
                LocalDateTime.now(),
                dashboardMapper.countUsers(),
                dashboardMapper.countUsersBetween(todayStart, tomorrowStart),
                dashboardMapper.countProducts(),
                dashboardMapper.countOnSaleProducts(),
                dashboardMapper.countOutOfStockProducts(),
                dashboardMapper.countLowStockProducts(LOW_STOCK_THRESHOLD),
                dashboardMapper.countOrders(),
                dashboardMapper.countOrdersBetween(todayStart, tomorrowStart),
                statusCounts.getOrDefault("PENDING_PAYMENT", 0L),
                statusCounts.getOrDefault("PAID", 0L),
                statusCounts.getOrDefault("SHIPPED", 0L),
                statusCounts.getOrDefault("COMPLETED", 0L),
                statusCounts.getOrDefault("CANCELLED", 0L),
                normalizeAmount(dashboardMapper.sumTotalSales()),
                normalizeAmount(dashboardMapper.sumSalesBetween(todayStart, tomorrowStart)),
                totalReviews,
                repliedReviews,
                totalReviews - repliedReviews,
                averageRating,
                salesTrend,
                topProducts,
                dashboardMapper.countReturnApplicationsBetween(todayStart, tomorrowStart),
                dashboardMapper.countPendingReturns(),
                dashboardMapper.countCompletedReturns(),
                normalizeAmount(dashboardMapper.sumCompletedRefundAmount()),
                normalizeAmount(dashboardMapper.sumCompletedRefundAmountBetween(todayStart, tomorrowStart)),
                returnRate,
                refundTrend);
    }

    private static BigDecimal normalizeAmount(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }
}
