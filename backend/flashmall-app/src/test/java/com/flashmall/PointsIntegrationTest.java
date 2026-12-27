package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = "flashmall.reconcile.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class PointsIntegrationTest extends ApiTestSupport {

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
    private JdbcTemplate jdbcTemplate;

    @Test
    void orderPaymentAwardsPointsOnActualPaidAmountIdempotently() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "积分分类");
        long productId = createPublishedProduct(adminToken, categoryId, "积分商品", "129.50", 5);
        String userToken = loginToken(registerUser(), "pass1234");

        expectError(get("/api/points/overview"), adminToken, 403, 40300, "无权限执行该操作");

        JsonNode initial = okData(get("/api/points/overview"), userToken, null);
        assertThat(initial.get("balance").asInt()).isZero();
        assertThat(initial.get("totalEarned").asInt()).isZero();
        assertThat(initial.get("orderPointsPerYuan").asInt()).isEqualTo(1);
        assertThat(initial.get("checkin").get("checkedToday").asBoolean()).isFalse();
        assertThat(initial.get("checkin").get("cycleDay").asInt()).isEqualTo(1);
        assertThat(initial.get("checkin").get("todayPoints").asInt()).isEqualTo(5);
        assertThat(initial.get("game").get("remaining").asInt()).isEqualTo(1);

        long couponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("积分测试券-" + suffix, "0.00", "5.00", 10)).get("id").asLong();
        long userCouponId = okData(post("/api/coupons/" + couponId + "/claim"), userToken, null)
                .get("id").asLong();
        JsonNode order = createOrderAndAwait(userToken,
                orderBody(List.of(cartItem(productId, 1)), userCouponId));
        long orderId = order.get("id").asLong();
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("124.50");

        JsonNode payment = okData(post("/api/orders/" + orderId + "/pay"), userToken, null);
        assertThat(payment.get("amount").decimalValue()).isEqualByComparingTo("124.50");

        JsonNode overview = okData(get("/api/points/overview"), userToken, null);
        assertThat(overview.get("balance").asInt()).isEqualTo(124);
        assertThat(overview.get("totalEarned").asInt()).isEqualTo(124);
        assertThat(overview.get("totalSpent").asInt()).isZero();

        JsonNode ledger = okData(get("/api/points/ledger?page=1&size=10"), userToken, null);
        assertThat(ledger.get("total").asLong()).isEqualTo(1);
        JsonNode row = ledger.get("records").get(0);
        assertThat(row.get("changeAmount").asInt()).isEqualTo(124);
        assertThat(row.get("balanceAfter").asInt()).isEqualTo(124);
        assertThat(row.get("bizType").asText()).isEqualTo("ORDER_REWARD");
        assertThat(row.get("description").asText()).contains("购物返积分").contains(order.get("orderNo").asText());
        assertThat(row.get("createdAt").isNull()).isFalse();

        // 重复支付幂等：返回同一流水，不重复发放积分
        JsonNode repeatedPay = okData(post("/api/orders/" + orderId + "/pay"), userToken, null);
        assertThat(repeatedPay.get("paymentNo").asText()).isEqualTo(payment.get("paymentNo").asText());
        assertThat(okData(get("/api/points/overview"), userToken, null).get("balance").asInt()).isEqualTo(124);
        assertThat(okData(get("/api/points/ledger?page=1&size=10"), userToken, null).get("total").asLong())
                .isEqualTo(1);

        // 积分流水分页参数校验
        expectError(get("/api/points/ledger?page=0"), userToken, 400, 40000, "页码不能小于 1");
        expectError(get("/api/points/ledger?size=101"), userToken, 400, 40000, "每页数量不能超过 100");
    }

    @Test
    void checkinStreakRewardsAndConflictWork() throws Exception {
        String user1Token = loginToken(registerUser(), "pass1234");
        JsonNode first = okData(post("/api/points/checkin"), user1Token, null);
        assertThat(first.get("points").asInt()).isEqualTo(5);
        assertThat(first.get("overview").get("balance").asInt()).isEqualTo(5);
        assertThat(first.get("overview").get("checkin").get("checkedToday").asBoolean()).isTrue();
        assertThat(first.get("overview").get("checkin").get("streakDays").asInt()).isEqualTo(1);
        assertThat(first.get("overview").get("checkin").get("cycleDay").asInt()).isEqualTo(1);
        assertThat(first.get("overview").get("checkin").get("todayPoints").asInt()).isEqualTo(5);
        expectError(post("/api/points/checkin"), user1Token, 409, 40900, "今日已签到，请明天再来");

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));

        // 连续签到第 6 天后再签到 → 第 7 天奖励 20
        String username2 = registerUser();
        String user2Token = loginToken(username2, "pass1234");
        Long user2Id = userId(username2);
        jdbcTemplate.update("INSERT INTO points_checkins (user_id, checkin_date, streak_days, points, created_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                user2Id, Date.valueOf(today.minusDays(1)), 6, 5, LocalDateTime.now());
        JsonNode beforeDay7 = okData(get("/api/points/overview"), user2Token, null);
        assertThat(beforeDay7.get("checkin").get("cycleDay").asInt()).isEqualTo(7);
        assertThat(beforeDay7.get("checkin").get("todayPoints").asInt()).isEqualTo(20);
        JsonNode day7 = okData(post("/api/points/checkin"), user2Token, null);
        assertThat(day7.get("points").asInt()).isEqualTo(20);
        assertThat(day7.get("overview").get("balance").asInt()).isEqualTo(20);
        assertThat(day7.get("overview").get("checkin").get("streakDays").asInt()).isEqualTo(7);
        assertThat(day7.get("overview").get("checkin").get("cycleDay").asInt()).isEqualTo(7);

        // 连续第 7 天后再签到 → 新周期第 1 天奖励 5
        String username3 = registerUser();
        String user3Token = loginToken(username3, "pass1234");
        Long user3Id = userId(username3);
        jdbcTemplate.update("INSERT INTO points_checkins (user_id, checkin_date, streak_days, points, created_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                user3Id, Date.valueOf(today.minusDays(1)), 7, 20, LocalDateTime.now());
        JsonNode day8 = okData(post("/api/points/checkin"), user3Token, null);
        assertThat(day8.get("points").asInt()).isEqualTo(5);
        assertThat(day8.get("overview").get("checkin").get("streakDays").asInt()).isEqualTo(8);
        assertThat(day8.get("overview").get("checkin").get("cycleDay").asInt()).isEqualTo(1);

        // 断签超过一天 → 从第 1 天重新开始
        String username4 = registerUser();
        String user4Token = loginToken(username4, "pass1234");
        Long user4Id = userId(username4);
        jdbcTemplate.update("INSERT INTO points_checkins (user_id, checkin_date, streak_days, points, created_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                user4Id, Date.valueOf(today.minusDays(2)), 5, 5, LocalDateTime.now());
        JsonNode brokenBefore = okData(get("/api/points/overview"), user4Token, null);
        assertThat(brokenBefore.get("checkin").get("streakDays").asInt()).isZero();
        assertThat(brokenBefore.get("checkin").get("cycleDay").asInt()).isEqualTo(1);
        JsonNode broken = okData(post("/api/points/checkin"), user4Token, null);
        assertThat(broken.get("points").asInt()).isEqualTo(5);
        assertThat(broken.get("overview").get("checkin").get("streakDays").asInt()).isEqualTo(1);

        JsonNode ledger = okData(get("/api/points/ledger?page=1&size=1"), user4Token, null);
        assertThat(ledger.get("total").asLong()).isEqualTo(1);
        assertThat(ledger.get("records").get(0).get("bizType").asText()).isEqualTo("CHECKIN");
        assertThat(ledger.get("records").get(0).get("description").asText()).contains("每日签到");
    }

    @Test
    void luckyWheelRewardsDailyLimitAndConcurrencyWork() throws Exception {
        String userToken = loginToken(registerUser(), "pass1234");
        JsonNode initial = okData(get("/api/points/overview"), userToken, null);
        assertThat(initial.get("game").get("dailyLimit").asInt()).isEqualTo(1);
        assertThat(initial.get("game").get("remaining").asInt()).isEqualTo(1);
        List<Integer> rewards = new ArrayList<>();
        initial.get("game").get("rewards").forEach(node -> rewards.add(node.asInt()));
        assertThat(rewards).containsExactly(1, 2, 3, 4, 5, 6, 8, 10);

        JsonNode spin = okData(post("/api/points/game/spin"), userToken, null);
        int reward = spin.get("rewardPoints").asInt();
        int rewardIndex = spin.get("rewardIndex").asInt();
        assertThat(rewards).contains(reward);
        assertThat(rewardIndex).isBetween(0, rewards.size() - 1);
        assertThat(rewards.get(rewardIndex)).isEqualTo(reward);
        assertThat(spin.get("overview").get("balance").asInt()).isEqualTo(reward);
        assertThat(spin.get("overview").get("game").get("playedToday").asInt()).isEqualTo(1);
        assertThat(spin.get("overview").get("game").get("remaining").asInt()).isZero();
        expectError(post("/api/points/game/spin"), userToken, 409, 40900, "今日抽奖次数已用完，请明天再来");

        JsonNode ledger = okData(get("/api/points/ledger?page=1&size=10"), userToken, null);
        assertThat(ledger.get("total").asLong()).isEqualTo(1);
        assertThat(ledger.get("records").get(0).get("bizType").asText()).isEqualTo("GAME_SPIN");
        assertThat(ledger.get("records").get(0).get("changeAmount").asInt()).isEqualTo(reward);

        // 并发抽奖：每日 1 次，只能成功 1 次
        String username = registerUser();
        String concurrentToken = loginToken(username, "pass1234");
        int attempts = 4;
        ExecutorService executor = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    var result = mockMvc.perform(post("/api/points/game/spin")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + concurrentToken))
                            .andReturn();
                    String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
                    JsonNode json = objectMapper.readTree(content);
                    int status = result.getResponse().getStatus();
                    if (status == 200 && json.get("code").asInt() == 0) {
                        return "OK";
                    }
                    if (status == 409 && json.get("code").asInt() == 40900
                            && "今日抽奖次数已用完，请明天再来".equals(json.get("message").asText())) {
                        return "LIMIT";
                    }
                    return "UNEXPECTED:" + status + ":" + content;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int success = 0;
            int limited = 0;
            List<String> unexpected = new ArrayList<>();
            for (Future<String> future : futures) {
                String outcome = future.get(30, TimeUnit.SECONDS);
                if ("OK".equals(outcome)) {
                    success++;
                } else if ("LIMIT".equals(outcome)) {
                    limited++;
                } else {
                    unexpected.add(outcome);
                }
            }
            assertThat(unexpected).isEmpty();
            assertThat(success).isEqualTo(1);
            assertThat(limited).isEqualTo(attempts - 1);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM points_ledger WHERE user_id = ? AND biz_type = 'GAME_SPIN'",
                Integer.class, userId(username))).isEqualTo(1);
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
        body.put("description", "积分测试优惠券");
        return body;
    }

    private Map<String, Object> cartItem(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private Map<String, Object> orderBody(List<Map<String, Object>> items, Long userCouponId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("receiverName", "张三");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区积分路 1 号");
        body.put("userCouponId", userCouponId);
        return body;
    }

    private Long userId(String username) {
        return jdbcTemplate.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
    }
}
