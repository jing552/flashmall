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
class SeckillIntegrationTest extends ApiTestSupport {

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
    void adminSeckillValidationAndPublicViewWork() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "秒杀校验分类");
        long productId = createPublishedProduct(adminToken, categoryId, "秒杀校验商品", "100.00", 10);

        expectError(post("/api/admin/seckill/activities"), adminToken, 400, 40000,
                "秒杀价需低于商品原价，请调整",
                seckillBody("高价秒杀", productId, "100.00", 2, 1, -1, 1));
        expectError(post("/api/admin/seckill/activities"), adminToken, 400, 40000,
                "秒杀数量超过商品当前可售库存，请调整",
                seckillBody("超量秒杀", productId, "59.90", 11, 1, -1, 1));
        expectError(post("/api/admin/seckill/activities"), adminToken, 400, 40000,
                "每人限购数量不能超过秒杀总量，请调整",
                seckillBody("限购异常", productId, "59.90", 2, 5, -1, 1));

        String name = "限时秒杀-" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode created = okData(post("/api/admin/seckill/activities"), adminToken,
                seckillBody(name, productId, "59.90", 2, 1, -1, 1));
        long activityId = created.get("id").asLong();
        assertThat(created.get("status").asText()).isEqualTo("ENABLED");
        assertThat(created.get("phase").asText()).isEqualTo("RUNNING");
        assertThat(created.get("claimedCount").asInt()).isZero();

        JsonNode publicList = okData(get("/api/seckill/activities"), null, null);
        JsonNode publicView = findById(publicList, activityId);
        assertThat(publicView).isNotNull();
        assertThat(publicView.get("status").asText()).isEqualTo("RUNNING");
        assertThat(publicView.get("seckillPrice").decimalValue()).isEqualByComparingTo("59.90");
        assertThat(publicView.get("perUserLimit").asInt()).isEqualTo(1);
        assertThat(publicView.has("totalQuantity")).isFalse();
        assertThat(publicView.has("claimedCount")).isFalse();
        assertThat(publicView.has("stock")).isFalse();

        JsonNode detail = okData(get("/api/seckill/activities/" + activityId), null, null);
        assertThat(detail.get("productId").asLong()).isEqualTo(productId);
        assertThat(detail.get("productPrice").decimalValue()).isEqualByComparingTo("100.00");

        JsonNode upcoming = okData(post("/api/admin/seckill/activities"), adminToken,
                seckillBody("即将开始秒杀", productId, "49.90", 1, 1, 1, 2));
        long upcomingId = upcoming.get("id").asLong();
        assertThat(upcoming.get("phase").asText()).isEqualTo("UPCOMING");
        JsonNode upcomingView = findById(okData(get("/api/seckill/activities"), null, null), upcomingId);
        assertThat(upcomingView).isNotNull();
        assertThat(upcomingView.get("status").asText()).isEqualTo("UPCOMING");

        JsonNode disabled = okData(patch("/api/admin/seckill/activities/" + activityId + "/status"),
                adminToken, Map.of("status", "DISABLED"));
        assertThat(disabled.get("status").asText()).isEqualTo("DISABLED");
        expectError(get("/api/seckill/activities/" + activityId), null, 404, 40400,
                "秒杀活动不存在或已结束，请看看其他活动");
        JsonNode adminPage = okData(get("/api/admin/seckill/activities?keyword=" + name), adminToken, null);
        assertThat(adminPage.get("total").asLong()).isEqualTo(1);
        assertThat(adminPage.get("records").get(0).get("totalQuantity").asInt()).isEqualTo(2);
    }

    @Test
    void seckillOrderFlowUsesSeckillPriceAndLimitsPerUser() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "秒杀下单分类");
        long productId = createPublishedProduct(adminToken, categoryId, "秒杀下单商品", "100.00", 10);
        long otherProductId = createPublishedProduct(adminToken, categoryId, "其他商品", "100.00", 10);
        String name = "用券秒杀-" + UUID.randomUUID().toString().substring(0, 8);
        long activityId = okData(post("/api/admin/seckill/activities"), adminToken,
                seckillBody(name, productId, "59.90", 5, 1, -1, 1)).get("id").asLong();

        long couponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("秒杀满减券-" + UUID.randomUUID().toString().substring(0, 8), "50.00", "10.00", 5))
                .get("id").asLong();

        String user1 = loginToken(registerUser(), "pass1234");
        String user2 = loginToken(registerUser(), "pass1234");

        okData(post("/api/cart/items"), user1, Map.of("productId", productId, "quantity", 1));
        long userCoupon1 = okData(post("/api/coupons/" + couponId + "/claim"), user1, null)
                .get("id").asLong();
        JsonNode checkoutCoupons = okData(get("/api/coupons/checkout?amount=59.90"), user1, null);
        assertThat(checkoutCoupons.get(0).get("usable").asBoolean()).isTrue();

        expectError(post("/api/orders").header("Idempotency-Key", "seckill-wrong-" + UUID.randomUUID()),
                user1, 400, 40000, "秒杀商品信息有变化，请刷新后重试",
                orderBody(List.of(cartItem(otherProductId, 1)), null, activityId));

        JsonNode order = createOrderAndAwait(user1,
                orderBody(List.of(cartItem(productId, 1)), userCoupon1, activityId));
        assertThat(order.get("originalAmount").decimalValue()).isEqualByComparingTo("59.90");
        assertThat(order.get("discountAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("49.90");
        assertThat(order.get("couponName").asText()).startsWith("秒杀满减券-");
        assertThat(order.get("seckillName").asText()).isEqualTo(name);
        assertThat(order.get("items").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("59.90");
        assertThat(order.get("items").get(0).get("subtotal").decimalValue()).isEqualByComparingTo("59.90");
        assertThat(stockOf(productId)).isEqualTo(9);
        // 秒杀下单不影响购物车里的同商品
        assertThat(okData(get("/api/cart"), user1, null).get("items")).hasSize(1);

        expectError(post("/api/orders").header("Idempotency-Key", "seckill-limit-" + UUID.randomUUID()),
                user1, 409, 40900, "已达到每人限购数量，请把机会留给其他朋友吧",
                orderBody(List.of(cartItem(productId, 1)), null, activityId));

        JsonNode order2 = createOrderAndAwait(user2, orderBody(List.of(cartItem(productId, 1)), null, activityId));
        assertThat(order2.get("totalAmount").decimalValue()).isEqualByComparingTo("59.90");
        JsonNode adminRow = okData(get("/api/admin/seckill/activities?keyword=" + name), adminToken, null)
                .get("records").get(0);
        assertThat(adminRow.get("claimedCount").asInt()).isEqualTo(2);

        JsonNode payment = okData(post("/api/orders/" + order.get("id").asLong() + "/pay"), user1, null);
        assertThat(payment.get("amount").decimalValue()).isEqualByComparingTo("49.90");
        assertThat(okData(get("/api/orders/" + order.get("id").asLong()), user1, null)
                .get("seckillName").asText()).isEqualTo(name);
        assertThat(okData(get("/api/admin/seckill/activities?keyword=" + name), adminToken, null)
                .get("records").get(0).get("claimedCount").asInt()).isEqualTo(2);

        // 取消秒杀订单后名额和每人限购额度都返还
        JsonNode cancelled = okData(post("/api/orders/" + order2.get("id").asLong() + "/cancel"), user2, null);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        JsonNode afterCancel = okData(get("/api/admin/seckill/activities?keyword=" + name), adminToken, null)
                .get("records").get(0);
        assertThat(afterCancel.get("claimedCount").asInt()).isEqualTo(1);
        JsonNode reorder = createOrderAndAwait(user2, orderBody(List.of(cartItem(productId, 1)), null, activityId));
        assertThat(reorder.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        okData(post("/api/orders/" + reorder.get("id").asLong() + "/cancel"), user2, null);
    }

    @Test
    void concurrentSeckillOrdersNeverOversell() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "并发秒杀分类");
        long productId = createPublishedProduct(adminToken, categoryId, "并发秒杀商品", "100.00", 10);
        String name = "并发秒杀-" + UUID.randomUUID().toString().substring(0, 8);
        long activityId = okData(post("/api/admin/seckill/activities"), adminToken,
                seckillBody(name, productId, "39.90", 2, 1, -1, 1)).get("id").asLong();

        int users = 5;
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
                    byte[] body = objectMapper.writeValueAsBytes(
                            orderBody(List.of(cartItem(productId, 1)), null, activityId));
                    var result = mockMvc.perform(post("/api/orders")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .header("Idempotency-Key", "seckill-conc-" + UUID.randomUUID())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn();
                    String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
                    JsonNode json = objectMapper.readTree(content);
                    int status = result.getResponse().getStatus();
                    if (status == 200 && json.get("code").asInt() == 0) {
                        return "OK";
                    }
                    if (status == 409 && "手慢了，秒杀商品已被抢光，请看看其他好物".equals(json.get("message").asText())) {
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
            assertThat(success).isEqualTo(2);
            assertThat(soldOut).isEqualTo(3);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }

        JsonNode adminRow = okData(get("/api/admin/seckill/activities?keyword=" + name), adminToken, null)
                .get("records").get(0);
        assertThat(adminRow.get("claimedCount").asInt()).isEqualTo(2);

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        int stock = 10;
        while (System.nanoTime() < deadline) {
            stock = stockOf(productId);
            if (stock == 8) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(stock).isEqualTo(8);
    }

    @Test
    void cancelledAndTimedOutSeckillOrdersReleaseQuota() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "超时秒杀分类");
        long productId = createPublishedProduct(adminToken, categoryId, "超时秒杀商品", "100.00", 5);
        String name = "超时秒杀-" + UUID.randomUUID().toString().substring(0, 8);
        long activityId = okData(post("/api/admin/seckill/activities"), adminToken,
                seckillBody(name, productId, "50.00", 1, 1, -1, 1)).get("id").asLong();
        String user1 = loginToken(registerUser(), "pass1234");
        String user2 = loginToken(registerUser(), "pass1234");

        JsonNode order = createOrderAndAwait(user1, orderBody(List.of(cartItem(productId, 1)), null, activityId));
        assertThat(claimedCount(adminToken, name)).isEqualTo(1);
        expectError(post("/api/orders").header("Idempotency-Key", "seckill-full-" + UUID.randomUUID()),
                user2, 409, 40900, "手慢了，秒杀商品已被抢光，请看看其他好物",
                orderBody(List.of(cartItem(productId, 1)), null, activityId));

        okData(post("/api/orders/" + order.get("id").asLong() + "/cancel"), user1, null);
        assertThat(claimedCount(adminToken, name)).isZero();

        JsonNode timeoutOrder = createOrderAndAwait(user2,
                orderBody(List.of(cartItem(productId, 1)), null, activityId));
        assertThat(claimedCount(adminToken, name)).isEqualTo(1);
        JsonNode timedOut = awaitOrderStatus(user2, timeoutOrder.get("id").asLong(), "CANCELLED", 20_000);
        assertThat(timedOut).as("unpaid seckill order should be cancelled by timeout").isNotNull();
        assertThat(timedOut.get("cancelReason").asText()).isEqualTo("超时未支付");
        assertThat(claimedCount(adminToken, name)).isZero();

        JsonNode again = createOrderAndAwait(user1, orderBody(List.of(cartItem(productId, 1)), null, activityId));
        assertThat(again.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        okData(post("/api/orders/" + again.get("id").asLong() + "/cancel"), user1, null);
    }

    private int claimedCount(String adminToken, String name) throws Exception {
        return okData(get("/api/admin/seckill/activities?keyword=" + name), adminToken, null)
                .get("records").get(0).get("claimedCount").asInt();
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

    private Map<String, Object> seckillBody(String name, long productId, String seckillPrice, int totalQuantity,
                                            int perUserLimit, int startOffsetHours, int endOffsetDays) {
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime start = startOffsetHours >= 0
                ? now.plusHours(startOffsetHours)
                : now.minusHours(-startOffsetHours);
        LocalDateTime end = endOffsetDays >= 1
                ? now.plusDays(endOffsetDays)
                : now.plusHours(1);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("productId", productId);
        body.put("seckillPrice", new BigDecimal(seckillPrice));
        body.put("totalQuantity", totalQuantity);
        body.put("perUserLimit", perUserLimit);
        body.put("startTime", start.format(formatter));
        body.put("endTime", end.format(formatter));
        body.put("description", "测试秒杀活动，数量有限");
        return body;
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

    private int stockOf(long productId) throws Exception {
        return okData(get("/api/products/" + productId), null, null).get("stock").asInt();
    }

    private Map<String, Object> cartItem(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private Map<String, Object> orderBody(List<Map<String, Object>> items, Long userCouponId, Long seckillId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("receiverName", "张三");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区测试路 1 号");
        if (userCouponId != null) {
            body.put("userCouponId", userCouponId);
        }
        if (seckillId != null) {
            body.put("seckillId", seckillId);
        }
        return body;
    }
}
