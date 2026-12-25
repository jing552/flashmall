package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
class CouponIntegrationTest extends ApiTestSupport {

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

    @Test
    void couponClaimLimitStockAndCheckoutWork() throws Exception {
        String adminToken = adminToken();
        String name = "满减测试券-" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode created = okData(post("/api/admin/coupons"), adminToken,
                couponBody(name, "100.00", "20.00", 2));
        long couponId = created.get("id").asLong();
        assertThat(created.get("claimedCount").asInt()).isZero();
        assertThat(created.get("status").asText()).isEqualTo("ENABLED");

        JsonNode campaign = okData(get("/api/coupons"), null, null);
        JsonNode listed = findById(campaign, couponId);
        assertThat(listed).isNotNull();
        assertThat(listed.get("claimState").asText()).isEqualTo("AVAILABLE");
        assertThat(listed.get("claimed").asBoolean()).isFalse();
        assertThat(listed.has("totalQuantity")).isFalse();
        assertThat(listed.has("claimedCount")).isFalse();

        String user1 = loginToken(registerUser(), "pass1234");
        String user2 = loginToken(registerUser(), "pass1234");
        String user3 = loginToken(registerUser(), "pass1234");

        JsonNode claimed = okData(post("/api/coupons/" + couponId + "/claim"), user1, null);
        assertThat(claimed.get("status").asText()).isEqualTo("UNUSED");
        assertThat(claimed.get("couponId").asLong()).isEqualTo(couponId);

        expectError(post("/api/coupons/" + couponId + "/claim"), user1, 409, 40900,
                "你已经领取过这张优惠券了，请勿重复领取");

        JsonNode campaignAfterClaim = okData(get("/api/coupons"), user1, null);
        JsonNode claimedView = findById(campaignAfterClaim, couponId);
        assertThat(claimedView).isNotNull();
        assertThat(claimedView.get("claimState").asText()).isEqualTo("CLAIMED");
        assertThat(claimedView.get("claimed").asBoolean()).isTrue();

        okData(post("/api/coupons/" + couponId + "/claim"), user2, null);
        expectError(post("/api/coupons/" + couponId + "/claim"), user3, 409, 40900,
                "优惠券已被领完，请看看其他优惠券吧");

        JsonNode mine = okData(get("/api/coupons/mine"), user1, null);
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("name").asText()).isEqualTo(name);

        JsonNode lowCheckout = okData(get("/api/coupons/checkout?amount=80.00"), user1, null);
        assertThat(lowCheckout).hasSize(1);
        assertThat(lowCheckout.get(0).get("usable").asBoolean()).isFalse();
        JsonNode okCheckout = okData(get("/api/coupons/checkout?amount=120.00"), user1, null);
        assertThat(okCheckout).hasSize(1);
        assertThat(okCheckout.get(0).get("usable").asBoolean()).isTrue();

        JsonNode adminPage = okData(get("/api/admin/coupons?keyword=" + name), adminToken, null);
        assertThat(adminPage.get("total").asLong()).isEqualTo(1);
        JsonNode adminRow = adminPage.get("records").get(0);
        assertThat(adminRow.get("claimedCount").asInt()).isEqualTo(2);
        assertThat(adminRow.get("totalQuantity").asInt()).isEqualTo(2);
        assertThat(adminRow.get("usedCount").asLong()).isZero();

        expectError(post("/api/admin/coupons"), adminToken, 400, 40000,
                "满减券的优惠金额需小于使用门槛，请调整",
                couponBody("错误门槛券-" + UUID.randomUUID(), "50.00", "50.00", 10));

        JsonNode disabled = okData(patch("/api/admin/coupons/" + couponId + "/status"), adminToken,
                Map.of("status", "DISABLED"));
        assertThat(disabled.get("status").asText()).isEqualTo("DISABLED");
        assertThat(findById(okData(get("/api/coupons"), null, null), couponId)).isNull();
    }

    @Test
    void orderLifecycleLocksUsesAndReleasesCoupon() throws Exception {
        String adminToken = adminToken();
        String name = "下单用券-" + UUID.randomUUID().toString().substring(0, 8);
        long couponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(name, "100.00", "20.00", 5)).get("id").asLong();

        long categoryId = createCategory(adminToken, "用券分类");
        long productId = createPublishedProduct(adminToken, categoryId, "用券商品", "100.00", 20);
        long cheapProductId = createPublishedProduct(adminToken, categoryId, "低价商品", "50.00", 20);

        String user1 = loginToken(registerUser(), "pass1234");
        String user2 = loginToken(registerUser(), "pass1234");
        String user3 = loginToken(registerUser(), "pass1234");

        long userCoupon1 = okData(post("/api/coupons/" + couponId + "/claim"), user1, null)
                .get("id").asLong();

        expectError(post("/api/orders").header("Idempotency-Key", "coupon-low-" + UUID.randomUUID()),
                user1, 400, 40000, "订单金额还未达到使用门槛，请重新选择优惠券",
                orderBody(List.of(cartItem(cheapProductId, 1)), userCoupon1));
        assertThat(okData(get("/api/coupons/mine"), user1, null).get(0).get("status").asText())
                .isEqualTo("UNUSED");

        JsonNode order = createOrderAndAwait(user1,
                orderBody(List.of(cartItem(productId, 1)), userCoupon1));
        long orderId = order.get("id").asLong();
        assertThat(order.get("originalAmount").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(order.get("discountAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(order.get("couponName").asText()).isEqualTo(name);
        assertThat(okData(get("/api/coupons/mine"), user1, null).get(0).get("status").asText())
                .isEqualTo("LOCKED");
        assertThat(okData(get("/api/coupons/checkout?amount=200.00"), user1, null)).isEmpty();

        expectError(post("/api/orders").header("Idempotency-Key", "coupon-dup-" + UUID.randomUUID()),
                user1, 409, 40900, "优惠券已被使用或暂不可用，请重新选择",
                orderBody(List.of(cartItem(productId, 1)), userCoupon1));

        JsonNode payment = okData(post("/api/orders/" + orderId + "/pay"), user1, null);
        assertThat(payment.get("amount").decimalValue()).isEqualByComparingTo("80.00");
        JsonNode usedCoupon = okData(get("/api/coupons/mine"), user1, null).get(0);
        assertThat(usedCoupon.get("status").asText()).isEqualTo("USED");
        assertThat(usedCoupon.get("usedAt").isNull()).isFalse();
        JsonNode adminRow = okData(get("/api/admin/coupons?keyword=" + name), adminToken, null)
                .get("records").get(0);
        assertThat(adminRow.get("usedCount").asLong()).isEqualTo(1);

        // 手动取消订单后优惠券返还，可再次使用
        long userCoupon2 = okData(post("/api/coupons/" + couponId + "/claim"), user2, null)
                .get("id").asLong();
        JsonNode cancelOrder = createOrderAndAwait(user2,
                orderBody(List.of(cartItem(productId, 1)), userCoupon2));
        assertThat(okData(get("/api/coupons/mine"), user2, null).get(0).get("status").asText())
                .isEqualTo("LOCKED");
        JsonNode cancelled = okData(post("/api/orders/" + cancelOrder.get("id").asLong() + "/cancel"),
                user2, null);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(okData(get("/api/coupons/mine"), user2, null).get(0).get("status").asText())
                .isEqualTo("UNUSED");
        JsonNode reusedOrder = createOrderAndAwait(user2,
                orderBody(List.of(cartItem(productId, 1)), userCoupon2));
        assertThat(reusedOrder.get("totalAmount").decimalValue()).isEqualByComparingTo("80.00");
        okData(post("/api/orders/" + reusedOrder.get("id").asLong() + "/pay"), user2, null);
        assertThat(okData(get("/api/coupons/mine"), user2, null).get(0).get("status").asText())
                .isEqualTo("USED");

        // 超时未支付自动取消后优惠券返还
        long userCoupon3 = okData(post("/api/coupons/" + couponId + "/claim"), user3, null)
                .get("id").asLong();
        JsonNode timeoutOrder = createOrderAndAwait(user3,
                orderBody(List.of(cartItem(productId, 1)), userCoupon3));
        JsonNode timedOut = awaitOrderStatus(user3, timeoutOrder.get("id").asLong(), "CANCELLED", 20_000);
        assertThat(timedOut).as("unpaid order should be cancelled by the RabbitMQ timeout message").isNotNull();
        assertThat(timedOut.get("cancelReason").asText()).isEqualTo("超时未支付");
        assertThat(okData(get("/api/coupons/mine"), user3, null).get(0).get("status").asText())
                .isEqualTo("UNUSED");
    }

    @Test
    void concurrentClaimsNeverOversell() throws Exception {
        String adminToken = adminToken();
        String name = "并发领券-" + UUID.randomUUID().toString().substring(0, 8);
        long couponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(name, "0.00", "5.00", 3)).get("id").asLong();

        int users = 6;
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            tokens.add(loginToken(registerUser(), "pass1234"));
        }
        ExecutorService executor = Executors.newFixedThreadPool(users);
        CountDownLatch ready = new CountDownLatch(users);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (String token : tokens) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    var result = mockMvc.perform(post("/api/coupons/" + couponId + "/claim")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                            .andReturn();
                    String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
                    JsonNode json = objectMapper.readTree(content);
                    int status = result.getResponse().getStatus();
                    if (status == 200 && json.get("code").asInt() == 0) {
                        return "OK";
                    }
                    if (status == 409 && "优惠券已被领完，请看看其他优惠券吧".equals(json.get("message").asText())) {
                        return "SOLD_OUT";
                    }
                    return "UNEXPECTED:" + status + ":" + content;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int success = 0;
            int soldOut = 0;
            List<String> unexpected = new ArrayList<>();
            for (Future<String> future : futures) {
                String outcome = future.get(30, TimeUnit.SECONDS);
                if ("OK".equals(outcome)) {
                    success++;
                } else if ("SOLD_OUT".equals(outcome)) {
                    soldOut++;
                } else {
                    unexpected.add(outcome);
                }
            }
            assertThat(unexpected).isEmpty();
            assertThat(success).isEqualTo(3);
            assertThat(soldOut).isEqualTo(3);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }

        JsonNode adminRow = okData(get("/api/admin/coupons?keyword=" + name), adminToken, null)
                .get("records").get(0);
        assertThat(adminRow.get("claimedCount").asInt()).isEqualTo(3);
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

    private Map<String, Object> couponBody(String name, String threshold, String discount, int totalQuantity) {
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("thresholdAmount", new BigDecimal(threshold));
        body.put("discountAmount", new BigDecimal(discount));
        body.put("totalQuantity", totalQuantity);
        body.put("claimStart", now.minusHours(1).format(formatter));
        body.put("claimEnd", now.plusDays(2).format(formatter));
        body.put("validStart", now.minusHours(1).format(formatter));
        body.put("validEnd", now.plusDays(3).format(formatter));
        body.put("description", "测试优惠券，全场通用");
        return body;
    }

    private JsonNode findById(JsonNode array, long id) {
        for (JsonNode item : array) {
            if (item.get("id").asLong() == id) {
                return item;
            }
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

    private Map<String, Object> cartItem(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private Map<String, Object> orderBody(List<Map<String, Object>> items, Long userCouponId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("receiverName", "张三");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区测试路 1 号");
        body.put("userCouponId", userCouponId);
        return body;
    }
}
