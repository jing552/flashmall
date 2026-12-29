package com.flashmall.admin.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AdminDashboardMapper {

    @Select("SELECT COUNT(*) FROM users")
    long countUsers();

    @Select("SELECT COUNT(*) FROM users WHERE created_at >= #{start} AND created_at < #{end}")
    long countUsersBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("SELECT COUNT(*) FROM products")
    long countProducts();

    @Select("SELECT COUNT(*) FROM products WHERE status = 'ON_SALE'")
    long countOnSaleProducts();

    @Select("SELECT COUNT(*) FROM inventory WHERE stock = 0")
    long countOutOfStockProducts();

    @Select("SELECT COUNT(*) FROM inventory WHERE stock > 0 AND stock <= #{threshold}")
    long countLowStockProducts(@Param("threshold") int threshold);

    @Select("SELECT COUNT(*) FROM orders")
    long countOrders();

    @Select("SELECT COUNT(*) FROM orders WHERE created_at >= #{start} AND created_at < #{end}")
    long countOrdersBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("SELECT status AS status, COUNT(*) AS total FROM orders GROUP BY status")
    List<OrderStatusCountRow> orderStatusCounts();

    @Select("SELECT COALESCE(SUM(total_amount), 0) FROM orders "
            + "WHERE status IN ('PAID', 'SHIPPED', 'COMPLETED')")
    BigDecimal sumTotalSales();

    @Select("SELECT COALESCE(SUM(total_amount), 0) FROM orders "
            + "WHERE status IN ('PAID', 'SHIPPED', 'COMPLETED') "
            + "AND paid_at >= #{start} AND paid_at < #{end}")
    BigDecimal sumSalesBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("SELECT COUNT(*) FROM reviews")
    long countReviews();

    @Select("SELECT COUNT(*) FROM reviews WHERE replied_at IS NOT NULL")
    long countRepliedReviews();

    @Select("SELECT COALESCE(AVG(rating), 0) FROM reviews")
    BigDecimal averageRating();

    @Select("SELECT DATE_FORMAT(paid_at, '%Y-%m-%d') AS sale_date, COUNT(*) AS order_count, "
            + "COALESCE(SUM(total_amount), 0) AS sales_amount FROM orders "
            + "WHERE status IN ('PAID', 'SHIPPED', 'COMPLETED') "
            + "AND paid_at >= #{start} AND paid_at < #{end} "
            + "GROUP BY DATE_FORMAT(paid_at, '%Y-%m-%d') ORDER BY sale_date")
    List<DailySalesRow> dailySales(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("SELECT p.id AS product_id, p.name AS name, p.price AS price, p.sales_count AS sales_count, "
            + "COALESCE(i.stock, 0) AS stock, p.status AS status FROM products p "
            + "LEFT JOIN inventory i ON i.product_id = p.id "
            + "ORDER BY p.sales_count DESC, p.id DESC LIMIT #{limit}")
    List<TopProductRow> topProducts(@Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM order_returns WHERE created_at >= #{start} AND created_at < #{end}")
    long countReturnApplicationsBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("SELECT COUNT(*) FROM order_returns WHERE status = 'PENDING_REVIEW'")
    long countPendingReturns();

    @Select("SELECT COUNT(*) FROM order_returns WHERE status = 'COMPLETED'")
    long countCompletedReturns();

    @Select("SELECT COALESCE(SUM(refund_amount), 0) FROM order_returns WHERE status = 'COMPLETED'")
    BigDecimal sumCompletedRefundAmount();

    @Select("SELECT COALESCE(SUM(refund_amount), 0) FROM order_returns "
            + "WHERE status = 'COMPLETED' AND completed_at >= #{start} AND completed_at < #{end}")
    BigDecimal sumCompletedRefundAmountBetween(@Param("start") LocalDateTime start,
                                               @Param("end") LocalDateTime end);

    @Select("SELECT COUNT(DISTINCT order_id) FROM order_returns WHERE status = 'COMPLETED'")
    long countOrdersWithCompletedReturn();

    @Select("SELECT COUNT(*) FROM orders WHERE paid_at IS NOT NULL")
    long countPaidOrders();

    @Select("SELECT DATE_FORMAT(completed_at, '%Y-%m-%d') AS refund_date, COUNT(*) AS refund_count, "
            + "COALESCE(SUM(refund_amount), 0) AS refund_amount FROM order_returns "
            + "WHERE status = 'COMPLETED' AND completed_at >= #{start} AND completed_at < #{end} "
            + "GROUP BY DATE_FORMAT(completed_at, '%Y-%m-%d') ORDER BY refund_date")
    List<DailyRefundRow> dailyRefunds(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    class OrderStatusCountRow {
        private String status;
        private long total;

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public long getTotal() {
            return total;
        }

        public void setTotal(long total) {
            this.total = total;
        }
    }

    class DailySalesRow {
        private String saleDate;
        private long orderCount;
        private BigDecimal salesAmount;

        public String getSaleDate() {
            return saleDate;
        }

        public void setSaleDate(String saleDate) {
            this.saleDate = saleDate;
        }

        public long getOrderCount() {
            return orderCount;
        }

        public void setOrderCount(long orderCount) {
            this.orderCount = orderCount;
        }

        public BigDecimal getSalesAmount() {
            return salesAmount;
        }

        public void setSalesAmount(BigDecimal salesAmount) {
            this.salesAmount = salesAmount;
        }
    }

    class DailyRefundRow {
        private String refundDate;
        private long refundCount;
        private BigDecimal refundAmount;

        public String getRefundDate() {
            return refundDate;
        }

        public void setRefundDate(String refundDate) {
            this.refundDate = refundDate;
        }

        public long getRefundCount() {
            return refundCount;
        }

        public void setRefundCount(long refundCount) {
            this.refundCount = refundCount;
        }

        public BigDecimal getRefundAmount() {
            return refundAmount;
        }

        public void setRefundAmount(BigDecimal refundAmount) {
            this.refundAmount = refundAmount;
        }
    }

    class TopProductRow {
        private Long productId;
        private String name;
        private BigDecimal price;
        private int salesCount;
        private int stock;
        private String status;

        public Long getProductId() {
            return productId;
        }

        public void setProductId(Long productId) {
            this.productId = productId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public BigDecimal getPrice() {
            return price;
        }

        public void setPrice(BigDecimal price) {
            this.price = price;
        }

        public int getSalesCount() {
            return salesCount;
        }

        public void setSalesCount(int salesCount) {
            this.salesCount = salesCount;
        }

        public int getStock() {
            return stock;
        }

        public void setStock(int stock) {
            this.stock = stock;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }
    }
}
