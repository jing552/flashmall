package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.product.entity.Product;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.review.entity.Review;
import com.flashmall.review.mapper.ReviewMapper;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration")
@AutoConfigureMockMvc
@Testcontainers
class AdminOperationsIntegrationTest extends ApiTestSupport {

    @MockitoBean
    private OrderTimeoutPublisher orderTimeoutPublisher;

    @MockitoBean
    private OrderCreatePublisher orderCreatePublisher;

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("flashmall")
            .withUsername("flashmall")
            .withPassword("flashmall");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private ReviewMapper reviewMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private ProductSkuMapper productSkuMapper;

    @Test
    void reviewReplyFlowWorks() throws Exception {
        String adminToken = adminToken();
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "回复分类-" + UUID.randomUUID().toString().substring(0, 8), "sortOrder", 1))
                .get("id").asLong();
        long productId = createPublishedProduct(adminToken, categoryId, "回复测试商品", "88.00", 10);

        String username = registerUser();
        JsonNode loginData = login(username, "pass1234");
        String userToken = loginData.get("accessToken").asText();
        long userId = loginData.get("user").get("id").asLong();
        long adminId = okData(get("/api/auth/me"), adminToken, null).get("id").asLong();

        LocalDateTime now = LocalDateTime.now();
        Order order = insertOrder(userId, "COMPLETED", "88.00", now, now, now, null);
        long orderItemId = insertOrderItem(order.getId(), productId, "回复测试商品", "88.00");
        long reviewId = insertReview(order.getId(), orderItemId, productId, userId, 5,
                "质量很好，物流很快", null, null);

        JsonNode publicBefore = okData(get("/api/products/" + productId + "/reviews?page=1&size=10"), null, null);
        assertThat(publicBefore.get("reviewCount").asLong()).isEqualTo(1);
        assertThat(publicBefore.get("averageRating").decimalValue()).isEqualByComparingTo("5.00");
        JsonNode publicReviewBefore = publicBefore.get("reviews").get("records").get(0);
        assertThat(publicReviewBefore.get("nickname").asText()).isEqualTo(username);
        assertThat(publicReviewBefore.get("content").asText()).isEqualTo("质量很好，物流很快");
        assertThat(publicReviewBefore.has("replyContent")).isFalse();

        expectError(put("/api/admin/reviews/" + reviewId + "/reply"), null, 401, 40100,
                "未登录或登录已过期", Map.of("content", "回复"));
        expectError(put("/api/admin/reviews/" + reviewId + "/reply"), userToken, 403, 40300,
                "无权限执行该操作", Map.of("content", "回复"));
        expectError(delete("/api/admin/reviews/" + reviewId + "/reply"), userToken, 403, 40300,
                "无权限执行该操作");

        JsonNode adminPageBefore = okData(get("/api/admin/reviews?page=1&size=10&productId=" + productId),
                adminToken, null);
        assertThat(adminPageBefore.get("total").asLong()).isEqualTo(1);
        assertThat(adminPageBefore.get("records").get(0).has("replyContent")).isFalse();
        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&replied=false"), adminToken, null)
                .get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&replied=true"), adminToken, null)
                .get("total").asLong()).isZero();

        expectError(put("/api/admin/reviews/" + reviewId + "/reply"), adminToken, 400, 40000,
                "回复内容不能为空", Map.of("content", "   "));
        expectError(put("/api/admin/reviews/" + reviewId + "/reply"), adminToken, 400, 40000,
                "回复内容不能超过 500 个字符", Map.of("content", "a".repeat(501)));
        expectError(put("/api/admin/reviews/99999999/reply"), adminToken, 404, 40400,
                "评价不存在", Map.of("content", "回复"));
        expectError(delete("/api/admin/reviews/99999999/reply"), adminToken, 404, 40400, "评价不存在");

        JsonNode replied = okData(put("/api/admin/reviews/" + reviewId + "/reply"), adminToken,
                Map.of("content", "  感谢您的认可，欢迎再次选购！  "));
        assertThat(replied.get("id").asLong()).isEqualTo(reviewId);
        assertThat(replied.get("productName").asText()).isEqualTo("回复测试商品");
        assertThat(replied.get("username").asText()).isEqualTo(username);
        assertThat(replied.get("rating").asInt()).isEqualTo(5);
        assertThat(replied.get("replyContent").asText()).isEqualTo("感谢您的认可，欢迎再次选购！");
        assertThat(replied.hasNonNull("repliedAt")).isTrue();
        Review stored = reviewMapper.selectById(reviewId);
        assertThat(stored.getReplyContent()).isEqualTo("感谢您的认可，欢迎再次选购！");
        assertThat(stored.getRepliedAt()).isNotNull();
        assertThat(stored.getRepliedBy()).isEqualTo(adminId);

        JsonNode publicAfter = okData(get("/api/products/" + productId + "/reviews?page=1&size=10"), null, null);
        JsonNode publicReviewAfter = publicAfter.get("reviews").get("records").get(0);
        assertThat(publicReviewAfter.get("replyContent").asText()).isEqualTo("感谢您的认可，欢迎再次选购！");
        assertThat(publicReviewAfter.hasNonNull("repliedAt")).isTrue();
        assertThat(publicAfter.get("reviewCount").asLong()).isEqualTo(1);

        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&replied=true"), adminToken, null)
                .get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&replied=false"), adminToken, null)
                .get("total").asLong()).isZero();
        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&keyword=再次选购"),
                adminToken, null).get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&keyword=质量很好"),
                adminToken, null).get("total").asLong()).isEqualTo(1);

        JsonNode edited = okData(put("/api/admin/reviews/" + reviewId + "/reply"), adminToken,
                Map.of("content", "已收到您的反馈，我们会继续努力。"));
        assertThat(edited.get("replyContent").asText()).isEqualTo("已收到您的反馈，我们会继续努力。");
        assertThat(edited.hasNonNull("repliedAt")).isTrue();

        JsonNode cleared = okData(delete("/api/admin/reviews/" + reviewId + "/reply"), adminToken, null);
        assertThat(cleared.has("replyContent")).isFalse();
        assertThat(cleared.has("repliedAt")).isFalse();
        Review clearedStored = reviewMapper.selectById(reviewId);
        assertThat(clearedStored.getReplyContent()).isNull();
        assertThat(clearedStored.getRepliedAt()).isNull();
        assertThat(clearedStored.getRepliedBy()).isNull();

        JsonNode publicCleared = okData(get("/api/products/" + productId + "/reviews?page=1&size=10"), null, null);
        assertThat(publicCleared.get("reviews").get("records").get(0).has("replyContent")).isFalse();
        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&replied=false"), adminToken, null)
                .get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/admin/reviews?productId=" + productId + "&replied=true"), adminToken, null)
                .get("total").asLong()).isZero();

        JsonNode clearedAgain = okData(delete("/api/admin/reviews/" + reviewId + "/reply"), adminToken, null);
        assertThat(clearedAgain.has("replyContent")).isFalse();
    }

    @Test
    void dashboardOverviewAggregatesBusinessMetrics() throws Exception {
        expectError(get("/api/admin/dashboard/overview"), null, 401, 40100, "未登录或登录已过期");
        String userToken = loginToken(registerUser(), "pass1234");
        expectError(get("/api/admin/dashboard/overview"), userToken, 403, 40300, "无权限执行该操作");

        String adminToken = adminToken();
        long adminId = okData(get("/api/auth/me"), adminToken, null).get("id").asLong();
        JsonNode before = okData(get("/api/admin/dashboard/overview"), adminToken, null);
        assertThat(before.get("salesTrend")).hasSize(7);
        assertThat(before.hasNonNull("generatedAt")).isTrue();

        String username = registerUser();
        JsonNode newUserLogin = login(username, "pass1234");
        long newUserId = newUserLogin.get("user").get("id").asLong();

        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "看板分类-" + UUID.randomUUID().toString().substring(0, 8), "sortOrder", 1))
                .get("id").asLong();
        long productA = createPublishedProduct(adminToken, categoryId, "看板商品A", "100.00", 5);
        long productB = createPublishedProduct(adminToken, categoryId, "看板商品B", "50.50", 0);
        Product productEntity = productMapper.selectById(productA);
        productEntity.setSalesCount(777);
        productMapper.updateById(productEntity);

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime yesterday = now.minusDays(1);
        Order paidOrder = insertOrder(newUserId, "PAID", "100.00", now, now, null, null);
        Order completedOrder = insertOrder(newUserId, "COMPLETED", "50.50", yesterday, yesterday,
                yesterday, null);
        insertOrder(newUserId, "PENDING_PAYMENT", "30.00", now, null, null, null);
        insertOrder(newUserId, "CANCELLED", "20.00", now, null, null, now);
        long paidItemId = insertOrderItem(paidOrder.getId(), productA, "看板商品A", "100.00");
        long completedItemId = insertOrderItem(completedOrder.getId(), productB, "看板商品B", "50.50");
        insertReview(paidOrder.getId(), paidItemId, productA, newUserId, 5,
                "看板评价A", "感谢评价", adminId);
        insertReview(completedOrder.getId(), completedItemId, productB, newUserId, 3,
                "看板评价B", null, null);

        JsonNode after = okData(get("/api/admin/dashboard/overview"), adminToken, null);

        assertThat(after.get("totalUsers").asLong() - before.get("totalUsers").asLong()).isEqualTo(1);
        assertThat(after.get("newUsersToday").asLong() - before.get("newUsersToday").asLong()).isEqualTo(1);
        assertThat(after.get("totalProducts").asLong() - before.get("totalProducts").asLong()).isEqualTo(2);
        assertThat(after.get("onSaleProducts").asLong() - before.get("onSaleProducts").asLong()).isEqualTo(2);
        assertThat(after.get("lowStockProducts").asLong() - before.get("lowStockProducts").asLong()).isEqualTo(1);
        assertThat(after.get("outOfStockProducts").asLong() - before.get("outOfStockProducts").asLong())
                .isEqualTo(1);

        assertThat(after.get("totalOrders").asLong() - before.get("totalOrders").asLong()).isEqualTo(4);
        assertThat(after.get("todayOrders").asLong() - before.get("todayOrders").asLong()).isEqualTo(3);
        assertThat(after.get("pendingPaymentOrders").asLong()
                - before.get("pendingPaymentOrders").asLong()).isEqualTo(1);
        assertThat(after.get("waitingShipOrders").asLong() - before.get("waitingShipOrders").asLong())
                .isEqualTo(1);
        assertThat(after.get("shippedOrders").asLong() - before.get("shippedOrders").asLong()).isZero();
        assertThat(after.get("completedOrders").asLong() - before.get("completedOrders").asLong()).isEqualTo(1);
        assertThat(after.get("cancelledOrders").asLong() - before.get("cancelledOrders").asLong()).isEqualTo(1);

        assertThat(after.get("totalSalesAmount").decimalValue()
                .subtract(before.get("totalSalesAmount").decimalValue())).isEqualByComparingTo("150.50");
        assertThat(after.get("todaySalesAmount").decimalValue()
                .subtract(before.get("todaySalesAmount").decimalValue())).isEqualByComparingTo("100.00");

        assertThat(after.get("totalReviews").asLong() - before.get("totalReviews").asLong()).isEqualTo(2);
        assertThat(after.get("repliedReviews").asLong() - before.get("repliedReviews").asLong()).isEqualTo(1);
        assertThat(after.get("pendingReplyReviews").asLong()
                - before.get("pendingReplyReviews").asLong()).isEqualTo(1);

        List<Review> allReviews = reviewMapper.selectList(null);
        BigDecimal expectedAverage = BigDecimal.valueOf(allReviews.stream()
                        .mapToInt(Review::getRating)
                        .average()
                        .orElse(0))
                .setScale(2, RoundingMode.HALF_UP);
        assertThat(after.get("averageRating").decimalValue()).isEqualByComparingTo(expectedAverage);

        JsonNode trend = after.get("salesTrend");
        JsonNode beforeTrend = before.get("salesTrend");
        assertThat(trend).hasSize(7);
        assertThat(trend.get(6).get("date").asText()).isEqualTo(LocalDate.now().toString());
        assertThat(trend.get(5).get("date").asText()).isEqualTo(LocalDate.now().minusDays(1).toString());
        assertThat(trend.get(6).get("salesAmount").decimalValue()
                .subtract(beforeTrend.get(6).get("salesAmount").decimalValue())).isEqualByComparingTo("100.00");
        assertThat(trend.get(5).get("salesAmount").decimalValue()
                .subtract(beforeTrend.get(5).get("salesAmount").decimalValue())).isEqualByComparingTo("50.50");
        assertThat(trend.get(6).get("orderCount").asLong()
                - beforeTrend.get(6).get("orderCount").asLong()).isEqualTo(1);
        assertThat(trend.get(5).get("orderCount").asLong()
                - beforeTrend.get(5).get("orderCount").asLong()).isEqualTo(1);

        JsonNode top = after.get("topProducts");
        assertThat(top.size()).isBetween(1, 5);
        assertThat(top.get(0).get("productId").asLong()).isEqualTo(productA);
        assertThat(top.get(0).get("name").asText()).isEqualTo("看板商品A");
        assertThat(top.get(0).get("price").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(top.get(0).get("salesCount").asInt()).isEqualTo(777);
        assertThat(top.get(0).get("stock").asInt()).isEqualTo(5);
        assertThat(top.get(0).get("status").asText()).isEqualTo("ON_SALE");
    }

    private long createPublishedProduct(String adminToken, long categoryId, String name, String price, int stock)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", name + " 描述");
        body.put("imageUrl", "");
        body.put("price", new BigDecimal(price));
        body.put("stock", stock);
        long productId = okData(post("/api/admin/products"), adminToken, body).get("id").asLong();
        okData(patch("/api/admin/products/" + productId + "/status"), adminToken, Map.of("status", "ON_SALE"));
        return productId;
    }

    private Order insertOrder(long userId, String status, String totalAmount, LocalDateTime createdAt,
                              LocalDateTime paidAt, LocalDateTime completedAt, LocalDateTime cancelledAt) {
        Order order = new Order();
        order.setOrderNo("FM" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        order.setUserId(userId);
        order.setStatus(status);
        order.setTotalAmount(new BigDecimal(totalAmount));
        order.setReceiverName("看板测试");
        order.setReceiverPhone("13800138000");
        order.setReceiverAddress("上海市测试路 1 号");
        order.setPaidAt(paidAt);
        order.setCompletedAt(completedAt);
        order.setCancelledAt(cancelledAt);
        if (cancelledAt != null) {
            order.setCancelReason("测试取消");
        }
        order.setCreatedAt(createdAt);
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.insert(order);
        return order;
    }

    private long insertOrderItem(long orderId, long productId, String productName, String price) {
        OrderItem item = new OrderItem();
        item.setOrderId(orderId);
        item.setProductId(productId);
        item.setSkuId(defaultSkuOf(productId).getId());
        item.setSkuName(defaultSkuOf(productId).getSpecSummary());
        item.setProductName(productName);
        item.setImageUrl("");
        item.setUnitPrice(new BigDecimal(price));
        item.setQuantity(1);
        item.setSubtotal(new BigDecimal(price));
        item.setCreatedAt(LocalDateTime.now());
        orderItemMapper.insert(item);
        return item.getId();
    }

    private ProductSku defaultSkuOf(long productId) {
        return productSkuMapper.selectList(com.baomidou.mybatisplus.core.toolkit.Wrappers
                        .<ProductSku>lambdaQuery()
                        .eq(ProductSku::getProductId, productId)
                        .eq(ProductSku::getEnabled, true)
                        .orderByAsc(ProductSku::getId))
                .stream().findFirst().orElseThrow();
    }

    private long insertReview(long orderId, long orderItemId, long productId, long userId, int rating,
                              String content, String replyContent, Long repliedBy) {
        Review review = new Review();
        review.setOrderId(orderId);
        review.setOrderItemId(orderItemId);
        review.setProductId(productId);
        review.setUserId(userId);
        review.setRating(rating);
        review.setContent(content);
        review.setReplyContent(replyContent);
        LocalDateTime now = LocalDateTime.now();
        if (replyContent != null) {
            review.setRepliedAt(now);
            review.setRepliedBy(repliedBy);
        }
        review.setCreatedAt(now);
        review.setUpdatedAt(now);
        reviewMapper.insert(review);
        return review.getId();
    }
}
