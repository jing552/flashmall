package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.product.entity.Inventory;
import com.flashmall.product.mapper.InventoryMapper;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = "flashmall.order.payment-timeout=8s")
@AutoConfigureMockMvc
@Testcontainers
class TradeApiIntegrationTest extends ApiTestSupport {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("flashmall")
            .withUsername("flashmall")
            .withPassword("flashmall");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @DynamicPropertySource
    static void middlewareProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private InventoryMapper inventoryMapper;

    @Test
    void tradeLifecycleAndReviewFlowWorks() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "数码");
        long keyboardId = createPublishedProduct(adminToken, categoryId, "机械键盘", "100.00", 10);
        long mouseId = createPublishedProduct(adminToken, categoryId, "无线鼠标", "50.00", 5);
        JsonNode keyboardBeforePay = okData(get("/api/products/" + keyboardId), null, null);
        assertThat(keyboardBeforePay.get("salesCount").asInt()).isZero();

        String username = registerUser();
        JsonNode loginData = login(username, "pass1234");
        String userToken = loginData.get("accessToken").asText();
        String otherToken = loginToken(registerUser(), "pass1234");

        JsonNode emptyCart = okData(get("/api/cart"), userToken, null);
        assertThat(emptyCart.get("items")).isEmpty();
        assertThat(emptyCart.get("totalQuantity").asInt()).isZero();
        assertThat(emptyCart.get("totalAmount").decimalValue()).isEqualByComparingTo("0.00");

        JsonNode cart = okData(post("/api/cart/items"), userToken,
                Map.of("productId", keyboardId, "quantity", 2));
        assertThat(cart.get("items")).hasSize(1);
        assertThat(cart.get("items").get(0).get("quantity").asInt()).isEqualTo(2);
        assertThat(cart.get("items").get(0).get("onSale").asBoolean()).isTrue();
        assertThat(cart.get("items").get(0).get("stockEnough").asBoolean()).isTrue();
        assertThat(cart.get("totalQuantity").asInt()).isEqualTo(2);
        assertThat(cart.get("totalAmount").decimalValue()).isEqualByComparingTo("200.00");

        cart = okData(post("/api/cart/items"), userToken, Map.of("productId", keyboardId, "quantity", 1));
        assertThat(cart.get("items").get(0).get("quantity").asInt()).isEqualTo(3);
        assertThat(cart.get("totalAmount").decimalValue()).isEqualByComparingTo("300.00");

        cart = okData(post("/api/cart/items"), userToken, Map.of("productId", mouseId, "quantity", 1));
        assertThat(cart.get("items")).hasSize(2);
        assertThat(cart.get("totalQuantity").asInt()).isEqualTo(4);
        assertThat(cart.get("totalAmount").decimalValue()).isEqualByComparingTo("350.00");

        cart = okData(put("/api/cart/items/" + keyboardId), userToken, Map.of("quantity", 2));
        assertThat(cart.get("totalQuantity").asInt()).isEqualTo(3);
        assertThat(cart.get("totalAmount").decimalValue()).isEqualByComparingTo("250.00");

        expectError(post("/api/cart/items"), userToken, 409, 40900,
                "「机械键盘」库存不足，请调整购物车中的数量后再试",
                Map.of("productId", keyboardId, "quantity", 9));
        expectError(put("/api/cart/items/" + mouseId), userToken, 409, 40900,
                "「无线鼠标」库存不足，请减少购买数量后再试", Map.of("quantity", 6));
        expectError(put("/api/cart/items/" + mouseId), userToken, 400, 40000, "请至少购买 1 件",
                Map.of("quantity", 0));
        expectError(post("/api/cart/items"), userToken, 404, 40400, "商品不存在，请刷新后重试",
                Map.of("productId", 99999999L, "quantity", 1));
        expectOk(delete("/api/cart/items/" + mouseId), userToken, null, 200);
        assertThat(okData(get("/api/cart"), userToken, null).get("items")).hasSize(1);
        cart = okData(post("/api/cart/items"), userToken, Map.of("productId", mouseId, "quantity", 1));
        assertThat(cart.get("items")).hasSize(2);

        expectError(post("/api/orders"), userToken, 400, 40000, "同一商品请合并购买数量后再下单",
                orderBody(List.of(cartItem(keyboardId, 1), cartItem(keyboardId, 2))));
        expectError(post("/api/orders"), userToken, 409, 40900,
                "「机械键盘」库存不足，请调整购买数量后再试",
                orderBody(List.of(cartItem(keyboardId, 100))));
        assertThat(stockOf(keyboardId)).isEqualTo(10);

        JsonNode order = createOrderAndAwait(userToken,
                orderBody(List.of(cartItem(keyboardId, 2), cartItem(mouseId, 1))));
        long orderId = order.get("id").asLong();
        String orderNo = order.get("orderNo").asText();
        assertThat(orderNo).startsWith("FM");
        assertThat(order.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("250.00");
        assertThat(order.get("username").asText()).isEqualTo(username);
        assertThat(order.get("receiverName").asText()).isEqualTo("张三");
        assertThat(order.get("receiverPhone").asText()).isEqualTo("13800138000");
        assertThat(order.get("receiverAddress").asText()).isEqualTo("上海市浦东新区测试路 1 号");
        assertThat(order.get("items")).hasSize(2);
        JsonNode firstItem = order.get("items").get(0);
        long keyboardItemId = firstItem.get("id").asLong();
        long mouseItemId = order.get("items").get(1).get("id").asLong();
        assertThat(firstItem.get("productName").asText()).isEqualTo("机械键盘");
        assertThat(firstItem.get("unitPrice").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(firstItem.get("quantity").asInt()).isEqualTo(2);
        assertThat(firstItem.get("subtotal").decimalValue()).isEqualByComparingTo("200.00");
        assertThat(firstItem.get("reviewed").asBoolean()).isFalse();
        assertThat(order.get("items").get(1).get("productName").asText()).isEqualTo("无线鼠标");
        assertThat(okData(get("/api/orders/active-count"), userToken, null).get("count").asLong()).isEqualTo(1);

        assertThat(stockOf(keyboardId)).isEqualTo(8);
        assertThat(stockOf(mouseId)).isEqualTo(4);
        assertThat(okData(get("/api/cart"), userToken, null).get("items")).isEmpty();

        expectError(get("/api/orders/" + orderId), otherToken, 404, 40400, "订单不存在");
        expectError(post("/api/orders/" + orderId + "/cancel"), otherToken, 404, 40400, "订单不存在");
        expectError(post("/api/orders/" + orderId + "/pay"), otherToken, 404, 40400, "订单不存在");
        expectError(get("/api/admin/orders/" + orderId), userToken, 403, 40300, "无权限执行该操作");
        expectError(post("/api/admin/orders/" + orderId + "/ship"), adminToken, 409, 40900, "仅已支付订单可发货");
        expectError(post("/api/orders/" + orderId + "/confirm"), userToken, 409, 40900, "仅已发货订单可确认收货");
        expectError(post("/api/orders/" + orderId + "/items/" + keyboardItemId + "/review"), userToken,
                409, 40900, "仅已完成订单可评价", Map.of("rating", 5, "content", "还不能评价"));

        JsonNode payment = okData(post("/api/orders/" + orderId + "/pay"), userToken, null);
        String paymentNo = payment.get("paymentNo").asText();
        assertThat(paymentNo).startsWith("PAY");
        assertThat(payment.get("status").asText()).isEqualTo("SUCCESS");
        assertThat(payment.get("channel").asText()).isEqualTo("MOCK");
        assertThat(payment.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(payment.get("orderNo").asText()).isEqualTo(orderNo);
        assertThat(payment.get("amount").decimalValue()).isEqualByComparingTo("250.00");
        assertThat(payment.get("paidAt").isNull()).isFalse();

        JsonNode paidOrder = okData(post("/api/orders/" + orderId + "/pay"), userToken, null);
        assertThat(paidOrder.get("paymentNo").asText()).isEqualTo(paymentNo);
        assertThat(okData(get("/api/products/" + keyboardId), null, null).get("salesCount").asInt()).isEqualTo(2);
        assertThat(okData(get("/api/products/" + mouseId), null, null).get("salesCount").asInt()).isEqualTo(1);
        JsonNode bestSellers = okData(get("/api/products?categoryId=" + categoryId + "&sort=sales_desc"),
                null, null);
        assertThat(bestSellers.get("records").get(0).get("name").asText()).isEqualTo("机械键盘");
        assertThat(bestSellers.get("records").get(1).get("name").asText()).isEqualTo("无线鼠标");
        JsonNode paidDetail = okData(get("/api/orders/" + orderId), userToken, null);
        assertThat(paidDetail.get("status").asText()).isEqualTo("PAID");
        assertThat(paidDetail.get("paidAt").isNull()).isFalse();
        assertThat(stockOf(keyboardId)).isEqualTo(8);
        expectError(post("/api/orders/" + orderId + "/cancel"), userToken, 409, 40900, "当前订单状态不可取消");

        JsonNode userOrders = okData(get("/api/orders?status=PAID&page=1&size=10"), userToken, null);
        assertThat(userOrders.get("total").asLong()).isEqualTo(1);
        assertThat(userOrders.get("records").get(0).get("items")).hasSize(2);
        expectError(get("/api/orders?status=UNKNOWN"), userToken, 400, 40000, "不支持的订单状态: UNKNOWN");

        JsonNode adminOrders = okData(get("/api/admin/orders?status=PAID&keyword=" + orderNo), adminToken, null);
        assertThat(adminOrders.get("total").asLong()).isEqualTo(1);
        assertThat(adminOrders.get("records").get(0).get("username").asText()).isEqualTo(username);
        assertThat(adminOrders.get("records").get(0).get("items")).hasSize(2);
        assertThat(okData(get("/api/admin/orders/" + orderId), adminToken, null).get("orderNo").asText())
                .isEqualTo(orderNo);

        JsonNode shipped = okData(post("/api/admin/orders/" + orderId + "/ship"), adminToken, null);
        assertThat(shipped.get("status").asText()).isEqualTo("SHIPPED");
        assertThat(shipped.get("shippedAt").isNull()).isFalse();
        assertThat(okData(post("/api/admin/orders/" + orderId + "/ship"), adminToken, null)
                .get("status").asText()).isEqualTo("SHIPPED");

        JsonNode completed = okData(post("/api/orders/" + orderId + "/confirm"), userToken, null);
        assertThat(completed.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(completed.get("completedAt").isNull()).isFalse();
        assertThat(okData(get("/api/orders/active-count"), userToken, null).get("count").asLong()).isZero();
        assertThat(okData(post("/api/orders/" + orderId + "/confirm"), userToken, null)
                .get("status").asText()).isEqualTo("COMPLETED");

        expectError(post("/api/orders/" + orderId + "/items/" + keyboardItemId + "/review"), otherToken,
                404, 40400, "订单不存在", Map.of("rating", 5, "content", "不是我的订单"));
        expectError(post("/api/orders/" + orderId + "/items/" + keyboardItemId + "/review"), userToken,
                400, 40000, "评分需在 1-5 之间", Map.of("rating", 6, "content", "评分越界"));
        expectError(post("/api/orders/" + orderId + "/items/" + keyboardItemId + "/review"), userToken,
                400, 40000, "评价内容不能为空", Map.of("rating", 5, "content", "   "));
        expectError(post("/api/orders/" + orderId + "/items/99999999/review"), userToken,
                404, 40400, "订单商品不存在", Map.of("rating", 5, "content", "不存在的商品"));

        JsonNode review = okData(post("/api/orders/" + orderId + "/items/" + keyboardItemId + "/review"), userToken,
                Map.of("rating", 5, "content", "质量很好，物流很快"));
        assertThat(review.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(review.get("orderItemId").asLong()).isEqualTo(keyboardItemId);
        assertThat(review.get("productId").asLong()).isEqualTo(keyboardId);
        assertThat(review.get("productName").asText()).isEqualTo("机械键盘");
        assertThat(review.get("username").asText()).isEqualTo(username);
        assertThat(review.get("nickname").asText()).isEqualTo(username);
        assertThat(review.get("rating").asInt()).isEqualTo(5);
        assertThat(review.get("content").asText()).isEqualTo("质量很好，物流很快");

        expectError(post("/api/orders/" + orderId + "/items/" + keyboardItemId + "/review"), userToken,
                409, 40900, "该商品已评价", Map.of("rating", 4, "content", "重复评价"));
        expectOk(post("/api/orders/" + orderId + "/items/" + mouseItemId + "/review"), userToken,
                Map.of("rating", 4, "content", "鼠标手感不错，包装完好"), 200);

        JsonNode reviewedOrder = okData(get("/api/orders/" + orderId), userToken, null);
        assertThat(reviewedOrder.get("items").get(0).get("reviewed").asBoolean()).isTrue();
        assertThat(reviewedOrder.get("items").get(1).get("reviewed").asBoolean()).isTrue();

        JsonNode productReviews = okData(get("/api/products/" + keyboardId + "/reviews?page=1&size=10"), null, null);
        assertThat(productReviews.get("reviewCount").asLong()).isEqualTo(1);
        assertThat(productReviews.get("averageRating").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(productReviews.get("reviews").get("records").get(0).get("nickname").asText()).isEqualTo(username);
        assertThat(productReviews.get("reviews").get("records").get(0).get("content").asText())
                .isEqualTo("质量很好，物流很快");
        assertThat(productReviews.get("reviews").get("records").get(0).has("username")).isFalse();
        assertThat(productReviews.get("reviews").get("records").get(0).has("userId")).isFalse();
        assertThat(okData(get("/api/products/" + mouseId + "/reviews"), null, null)
                .get("averageRating").decimalValue()).isEqualByComparingTo("4.00");
        expectError(get("/api/products/99999999/reviews"), null, 404, 40400, "商品不存在或已下架");
        expectError(get("/api/products/" + keyboardId + "/reviews?size=101"), null, 400, 40000,
                "每页数量不能超过 100");

        JsonNode adminReviews = okData(get("/api/admin/reviews?productId=" + keyboardId), adminToken, null);
        assertThat(adminReviews.get("total").asLong()).isEqualTo(1);
        JsonNode adminReview = adminReviews.get("records").get(0);
        assertThat(adminReview.get("username").asText()).isEqualTo(username);
        assertThat(adminReview.get("nickname").asText()).isEqualTo(username);
        assertThat(adminReview.get("productName").asText()).isEqualTo("机械键盘");
        assertThat(okData(get("/api/admin/reviews?productId=" + keyboardId + "&rating=5&keyword=质量"),
                adminToken, null).get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/admin/reviews?productId=" + keyboardId + "&rating=4"),
                adminToken, null).get("total").asLong()).isZero();
        expectError(get("/api/admin/reviews"), userToken, 403, 40300, "无权限执行该操作");
    }

    @Test
    void manualCancelIsIdempotentAndRestoresStockOnce() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "取消测试");
        long productId = createPublishedProduct(adminToken, categoryId, "待取消商品", "10.00", 5);
        String userToken = loginToken(registerUser(), "pass1234");
        String otherToken = loginToken(registerUser(), "pass1234");

        JsonNode order = createOrderAndAwait(userToken, orderBody(List.of(cartItem(productId, 2))));
        long orderId = order.get("id").asLong();
        long itemId = order.get("items").get(0).get("id").asLong();
        assertThat(stockOf(productId)).isEqualTo(3);

        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/review"), userToken,
                400, 40000, "评分需在 1-5 之间", Map.of("rating", 0, "content", "参数错误"));
        expectError(post("/api/orders/" + orderId + "/cancel"), otherToken, 404, 40400, "订单不存在");
        expectError(post("/api/orders/" + orderId + "/confirm"), userToken, 409, 40900, "仅已发货订单可确认收货");

        JsonNode cancelled = okData(post("/api/orders/" + orderId + "/cancel"), userToken, null);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancelReason").asText()).isEqualTo("用户取消");
        assertThat(cancelled.get("cancelledAt").isNull()).isFalse();
        assertThat(stockOf(productId)).isEqualTo(5);

        JsonNode cancelledAgain = okData(post("/api/orders/" + orderId + "/cancel"), userToken, null);
        assertThat(cancelledAgain.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelledAgain.get("cancelReason").asText()).isEqualTo("用户取消");
        assertThat(stockOf(productId)).isEqualTo(5);

        expectError(post("/api/orders/" + orderId + "/pay"), userToken, 409, 40900, "订单已取消，无法支付");
        expectError(post("/api/admin/orders/" + orderId + "/ship"), adminToken, 409, 40900, "仅已支付订单可发货");
        expectError(post("/api/orders/" + orderId + "/confirm"), userToken, 409, 40900, "仅已发货订单可确认收货");
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/review"), userToken,
                409, 40900, "仅已完成订单可评价", Map.of("rating", 5, "content", "取消订单不可评价"));
        assertThat(stockOf(productId)).isEqualTo(5);

        JsonNode reordered = createOrderAndAwait(userToken, orderBody(List.of(cartItem(productId, 5))));
        assertThat(reordered.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(stockOf(productId)).isZero();
        okData(post("/api/orders/" + reordered.get("id").asLong() + "/cancel"), userToken, null);
        assertThat(stockOf(productId)).isEqualTo(5);
    }

    @Test
    void unpaidOrderAutoCancelsAfterTimeoutWithoutTouchingPaidOrder() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "超时测试");
        long productId = createPublishedProduct(adminToken, categoryId, "超时商品", "20.00", 5);
        String userToken = loginToken(registerUser(), "pass1234");

        JsonNode unpaid = createOrderAndAwait(userToken, orderBody(List.of(cartItem(productId, 2))));
        long unpaidId = unpaid.get("id").asLong();
        JsonNode paid = createOrderAndAwait(userToken, orderBody(List.of(cartItem(productId, 1))));
        long paidId = paid.get("id").asLong();
        assertThat(stockOf(productId)).isEqualTo(2);

        JsonNode payment = okData(post("/api/orders/" + paidId + "/pay"), userToken, null);
        assertThat(payment.get("status").asText()).isEqualTo("SUCCESS");
        assertThat(okData(get("/api/orders/" + paidId), userToken, null).get("status").asText()).isEqualTo("PAID");

        JsonNode timedOut = awaitOrderStatus(userToken, unpaidId, "CANCELLED", 20_000);
        assertThat(timedOut).as("unpaid order should be cancelled by the RabbitMQ timeout message").isNotNull();
        assertThat(timedOut.get("cancelReason").asText()).isEqualTo("超时未支付");
        assertThat(timedOut.get("cancelledAt").isNull()).isFalse();
        assertThat(stockOf(productId)).isEqualTo(4);

        JsonNode paidAfterTimeout = okData(get("/api/orders/" + paidId), userToken, null);
        assertThat(paidAfterTimeout.get("status").asText()).isEqualTo("PAID");
        assertThat(paidAfterTimeout.hasNonNull("cancelReason")).isFalse();

        JsonNode cancelledAgain = okData(post("/api/orders/" + unpaidId + "/cancel"), userToken, null);
        assertThat(cancelledAgain.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelledAgain.get("cancelReason").asText()).isEqualTo("超时未支付");
        assertThat(stockOf(productId)).isEqualTo(4);
        expectError(post("/api/orders/" + unpaidId + "/pay"), userToken, 409, 40900, "订单已取消，无法支付");
    }

    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "并发测试");
        long productId = createPublishedProduct(adminToken, categoryId, "限量商品", "1.00", 10);
        String userToken = loginToken(registerUser(), "pass1234");
        byte[] body = objectMapper.writeValueAsBytes(orderBody(List.of(cartItem(productId, 1))));

        int taskCount = 30;
        int threadCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < taskCount; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        var result = mockMvc.perform(post("/api/orders")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                                        .header("Idempotency-Key", "conc-" + UUID.randomUUID())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
                        JsonNode json = objectMapper.readTree(content);
                        int status = result.getResponse().getStatus();
                        if (status == 200 && json.get("code").asInt() == 0) {
                            return "OK";
                        }
                        if (status == 409 && "「限量商品」库存不足，请调整购买数量后再试".equals(json.get("message").asText())) {
                            return "STOCK";
                        }
                        return "UNEXPECTED:" + status + ":" + content;
                    } catch (Exception ex) {
                        return "ERR:" + ex.getClass().getSimpleName() + ":" + ex.getMessage();
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int success = 0;
            int stockFailures = 0;
            List<String> unexpected = new ArrayList<>();
            for (Future<String> future : futures) {
                String result = future.get(30, TimeUnit.SECONDS);
                if ("OK".equals(result)) {
                    success++;
                } else if ("STOCK".equals(result)) {
                    stockFailures++;
                } else {
                    unexpected.add(result);
                }
            }
            assertThat(unexpected).isEmpty();
            assertThat(success).isEqualTo(10);
            assertThat(stockFailures).isEqualTo(20);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        long createdItems = 0;
        while (System.nanoTime() < deadline) {
            createdItems = orderItemMapper.selectCount(
                    com.baomidou.mybatisplus.core.toolkit.Wrappers.<OrderItem>lambdaQuery()
                            .eq(OrderItem::getProductId, productId));
            if (createdItems == 10L) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(createdItems).isEqualTo(10L);
        Inventory inventory = inventoryMapper.selectById(productId);
        assertThat(inventory.getStock()).isZero();
        assertThat(stockOf(productId)).isZero();
    }

    @Test
    void idempotentSubmissionCreatesSingleOrder() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "幂等测试");
        long productId = createPublishedProduct(adminToken, categoryId, "幂等商品", "10.00", 5);
        String userToken = loginToken(registerUser(), "pass1234");
        String otherToken = loginToken(registerUser(), "pass1234");
        Map<String, Object> body = orderBody(List.of(cartItem(productId, 2)));
        String idempotencyKey = "idem-" + UUID.randomUUID();

        JsonNode first = okData(post("/api/orders").header("Idempotency-Key", idempotencyKey), userToken, body);
        String orderNo = first.get("orderNo").asText();
        assertThat(orderNo).startsWith("FM");
        assertThat(first.get("status").asText()).isEqualTo("CREATING");
        assertThat(first.hasNonNull("id")).isFalse();

        JsonNode second = okData(post("/api/orders").header("Idempotency-Key", idempotencyKey), userToken, body);
        assertThat(second.get("orderNo").asText()).isEqualTo(orderNo);

        JsonNode order = awaitOrderCreated(userToken, orderNo);
        long orderId = order.get("id").asLong();
        assertThat(order.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(order.get("items")).hasSize(1);
        assertThat(order.get("items").get(0).get("quantity").asInt()).isEqualTo(2);
        assertThat(stockOf(productId)).isEqualTo(3);

        JsonNode replay = okData(post("/api/orders").header("Idempotency-Key", idempotencyKey), userToken, body);
        assertThat(replay.get("id").asLong()).isEqualTo(orderId);
        assertThat(replay.get("orderNo").asText()).isEqualTo(orderNo);
        assertThat(replay.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(stockOf(productId)).isEqualTo(3);
        assertThat(okData(get("/api/orders?page=1&size=10"), userToken, null).get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/orders/submissions/" + orderNo), userToken, null).get("id").asLong())
                .isEqualTo(orderId);

        expectError(get("/api/orders/submissions/" + orderNo), otherToken, 404, 40400, "订单不存在");
        expectError(get("/api/orders/submissions/FM-NOT-EXISTS"), userToken, 404, 40400, "订单不存在");
        expectError(post("/api/orders").header("Idempotency-Key", "bad key!"), userToken, 400, 40000,
                "幂等键格式不正确（最多 64 位字母、数字、下划线或连字符）", body);

        okData(post("/api/orders/" + orderId + "/cancel"), userToken, null);
        assertThat(stockOf(productId)).isEqualTo(5);
    }

    @Test
    void sellerOrderReadOnlyPanelShowsOwnShopOrdersAndStats() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "卖家订单分类-" + suffix);

        String seller1Username = "ord_s1_" + suffix;
        String seller1Shop = "卖家订单店-" + suffix;
        okData(post("/api/admin/sellers"), adminToken,
                sellerBody(seller1Username, seller1Shop));
        String seller1Token = loginToken(seller1Username, "pass1234");
        long ownProductId = createSellerPublishedProduct(seller1Token, categoryId,
                "本店订单商品-" + suffix, "30.00", 10);

        String seller2Username = "ord_s2_" + suffix;
        okData(post("/api/admin/sellers"), adminToken,
                sellerBody(seller2Username, "其他卖家订单店-" + suffix));
        String seller2Token = loginToken(seller2Username, "pass1234");
        long otherProductId = createSellerPublishedProduct(seller2Token, categoryId,
                "其他店铺订单商品-" + suffix, "50.00", 10);

        String buyerToken = loginToken(registerUser(), "pass1234");
        JsonNode order = createOrderAndAwait(buyerToken,
                orderBody(List.of(cartItem(ownProductId, 2), cartItem(otherProductId, 1))));
        long orderId = order.get("id").asLong();
        String orderNo = order.get("orderNo").asText();
        okData(post("/api/orders/" + orderId + "/pay"), buyerToken, null);

        JsonNode page = okData(get("/api/seller/orders?page=1&size=10"), seller1Token, null);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode record = page.get("records").get(0);
        assertThat(record.get("id").asLong()).isEqualTo(orderId);
        assertThat(record.get("orderNo").asText()).isEqualTo(orderNo);
        assertThat(record.get("status").asText()).isEqualTo("PAID");
        assertThat(record.get("ownAmount").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(record.get("ownQuantity").asInt()).isEqualTo(2);
        assertThat(record.get("items")).hasSize(1);
        assertThat(record.get("items").get(0).get("productName").asText())
                .isEqualTo("本店订单商品-" + suffix);
        assertThat(record.get("items").get(0).get("quantity").asInt()).isEqualTo(2);
        assertThat(record.has("receiverPhone")).isFalse();
        assertThat(record.has("receiverAddress")).isFalse();
        assertThat(record.get("items").toString()).doesNotContain("其他店铺订单商品-" + suffix);

        JsonNode stats = okData(get("/api/seller/orders/stats"), seller1Token, null);
        assertThat(stats.get("totalOrders").asLong()).isEqualTo(1);
        assertThat(stats.get("pendingPaymentOrders").asLong()).isZero();
        assertThat(stats.get("pendingShipmentOrders").asLong()).isEqualTo(1);
        assertThat(stats.get("shippedOrders").asLong()).isZero();
        assertThat(stats.get("totalSalesAmount").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(stats.get("todaySalesAmount").decimalValue()).isEqualByComparingTo("60.00");

        assertThat(okData(get("/api/seller/orders?status=PAID"), seller1Token, null)
                .get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/seller/orders?status=SHIPPED"), seller1Token, null)
                .get("total").asLong()).isZero();
        assertThat(okData(get("/api/seller/orders?keyword=本店订单商品-" + suffix), seller1Token, null)
                .get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/seller/orders?keyword=" + orderNo), seller1Token, null)
                .get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/seller/orders?keyword=不存在商品-" + suffix), seller1Token, null)
                .get("total").asLong()).isZero();

        JsonNode otherPage = okData(get("/api/seller/orders?page=1&size=10"), seller2Token, null);
        assertThat(otherPage.get("total").asLong()).isEqualTo(1);
        JsonNode otherRecord = otherPage.get("records").get(0);
        assertThat(otherRecord.get("ownAmount").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(otherRecord.get("ownQuantity").asInt()).isEqualTo(1);
        assertThat(otherRecord.get("items")).hasSize(1);
        assertThat(otherRecord.get("items").get(0).get("productName").asText())
                .isEqualTo("其他店铺订单商品-" + suffix);
        assertThat(otherRecord.get("items").toString()).doesNotContain("本店订单商品-" + suffix);
        assertThat(otherRecord.has("receiverPhone")).isFalse();
        JsonNode otherStats = okData(get("/api/seller/orders/stats"), seller2Token, null);
        assertThat(otherStats.get("totalOrders").asLong()).isEqualTo(1);
        assertThat(otherStats.get("pendingShipmentOrders").asLong()).isEqualTo(1);
        assertThat(otherStats.get("totalSalesAmount").decimalValue()).isEqualByComparingTo("50.00");
        String noOrderSeller = "ord_s3_" + suffix;
        okData(post("/api/admin/sellers"), adminToken, sellerBody(noOrderSeller, "无订单卖家店-" + suffix));
        JsonNode noOrderPage = okData(get("/api/seller/orders?page=1&size=10"),
                loginToken(noOrderSeller, "pass1234"), null);
        assertThat(noOrderPage.get("total").asLong()).isZero();
        JsonNode noOrderStats = okData(get("/api/seller/orders/stats"),
                loginToken(noOrderSeller, "pass1234"), null);
        assertThat(noOrderStats.get("totalOrders").asLong()).isZero();
        assertThat(noOrderStats.get("totalSalesAmount").decimalValue()).isEqualByComparingTo("0.00");
        expectError(get("/api/seller/orders"), buyerToken, 403, 40300, "无权限执行该操作");
        expectError(get("/api/seller/orders"), adminToken, 403, 40300, "无权限执行该操作");

        okData(post("/api/admin/orders/" + orderId + "/ship"), adminToken, null);
        JsonNode shippedPage = okData(get("/api/seller/orders?status=SHIPPED"), seller1Token, null);
        assertThat(shippedPage.get("total").asLong()).isEqualTo(1);
        assertThat(shippedPage.get("records").get(0).get("status").asText()).isEqualTo("SHIPPED");
        assertThat(shippedPage.get("records").get(0).get("shippedAt").isNull()).isFalse();
        JsonNode statsAfterShip = okData(get("/api/seller/orders/stats"), seller1Token, null);
        assertThat(statsAfterShip.get("pendingShipmentOrders").asLong()).isZero();
        assertThat(statsAfterShip.get("shippedOrders").asLong()).isEqualTo(1);
        assertThat(statsAfterShip.get("totalSalesAmount").decimalValue()).isEqualByComparingTo("60.00");
    }

    private long createSellerPublishedProduct(String sellerToken, long categoryId, String name,
                                              String price, int stock) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", name + " 描述");
        body.put("imageUrl", "https://example.com/" + UUID.randomUUID() + ".jpg");
        body.put("price", new BigDecimal(price));
        body.put("stock", stock);
        long productId = okData(post("/api/seller/products"), sellerToken, body).get("id").asLong();
        okData(patch("/api/seller/products/" + productId + "/status"), sellerToken,
                Map.of("status", "ON_SALE"));
        return productId;
    }

    private Map<String, Object> sellerBody(String username, String shopName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("password", "pass1234");
        body.put("nickname", username + "掌柜");
        body.put("shopName", shopName);
        body.put("description", shopName + "简介");
        return body;
    }

    private JsonNode awaitOrderStatus(String userToken, long orderId, String expectedStatus, long timeoutMillis)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (System.nanoTime() < deadline) {
            JsonNode order = okData(get("/api/orders/" + orderId), userToken, null);
            if (expectedStatus.equals(order.get("status").asText())) {
                return order;
            }
            Thread.sleep(250);
        }
        return null;
    }

    private long createCategory(String adminToken, String name) throws Exception {
        String uniqueName = name + "-" + UUID.randomUUID().toString().substring(0, 8);
        return okData(post("/api/admin/categories"), adminToken,
                Map.of("name", uniqueName, "sortOrder", 1)).get("id").asLong();
    }

    private long createPublishedProduct(String adminToken, long categoryId, String name, String price, int stock)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", name + " 描述");
        body.put("imageUrl", "https://example.com/" + UUID.randomUUID() + ".jpg");
        body.put("price", new BigDecimal(price));
        body.put("stock", stock);
        long productId = okData(post("/api/admin/products"), adminToken, body).get("id").asLong();
        JsonNode published = okData(patch("/api/admin/products/" + productId + "/status"), adminToken,
                Map.of("status", "ON_SALE"));
        assertThat(published.get("status").asText()).isEqualTo("ON_SALE");
        return productId;
    }

    private int stockOf(long productId) throws Exception {
        return okData(get("/api/products/" + productId), null, null).get("stock").asInt();
    }

    private Map<String, Object> cartItem(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private Map<String, Object> orderBody(List<Map<String, Object>> items) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("receiverName", "张三");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区测试路 1 号");
        return body;
    }
}
