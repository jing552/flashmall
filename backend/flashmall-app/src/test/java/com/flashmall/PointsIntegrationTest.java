package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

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

    @Test
    void couponRewardRedemptionDeductsPointsAndIssuesCoupon() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = registerUser();
        String userToken = loginToken(username, "pass1234");

        long couponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("积分兑换券-" + suffix, "100.00", "15.00", 5)).get("id").asLong();
        JsonNode adjust = okData(post("/api/admin/points/adjust"), adminToken,
                Map.of("username", username, "points", 100, "reason", "测试发放积分"));
        assertThat(adjust.get("balance").asInt()).isEqualTo(100);

        Map<String, Object> rewardBody = rewardBody("积分兑换满减券-" + suffix, "COUPON", couponId, null,
                30, 2, 1, 1);
        JsonNode reward = okData(post("/api/admin/points/rewards"), adminToken, rewardBody);
        long rewardId = reward.get("id").asLong();
        assertThat(reward.get("targetName").asText()).isEqualTo("积分兑换券-" + suffix);
        assertThat(reward.get("stock").asInt()).isEqualTo(2);
        assertThat(reward.get("exchangedCount").asInt()).isZero();

        JsonNode rewards = okData(get("/api/points/rewards"), userToken, null);
        JsonNode rewardView = findById(rewards, rewardId);
        assertThat(rewardView.get("available").asBoolean()).isTrue();
        assertThat(rewardView.get("limitReached").asBoolean()).isFalse();
        assertThat(rewardView.has("stock")).isFalse();

        JsonNode result = okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", rewardId));
        assertThat(result.get("redemption").get("status").asText()).isEqualTo("COMPLETED");
        assertThat(result.get("redemption").get("pointsCost").asInt()).isEqualTo(30);
        assertThat(result.get("overview").get("balance").asInt()).isEqualTo(70);
        assertThat(result.get("overview").get("totalSpent").asInt()).isEqualTo(30);

        JsonNode mine = okData(get("/api/coupons/mine"), userToken, null);
        assertThat(mine).anySatisfy(coupon -> {
            assertThat(coupon.get("couponId").asLong()).isEqualTo(couponId);
            assertThat(coupon.get("status").asText()).isEqualTo("UNUSED");
        });
        expectError(post("/api/points/redemptions"), userToken, 409, 40900,
                "该奖励今日兑换次数已用完，请明天再来", Map.of("rewardId", rewardId));
        JsonNode adminRewards = okData(get("/api/admin/points/rewards?keyword=积分兑换满减券-" + suffix),
                adminToken, null);
        JsonNode adminReward = adminRewards.get("records").get(0);
        assertThat(adminReward.get("stock").asInt()).isEqualTo(1);
        assertThat(adminReward.get("exchangedCount").asInt()).isEqualTo(1);

        JsonNode ledger = okData(get("/api/points/ledger?page=1&size=10"), userToken, null);
        assertThat(ledger.get("total").asLong()).isEqualTo(2);
        assertThat(ledger.get("records").findValuesAsText("bizType")).contains("POINTS_EXCHANGE", "ADMIN_ADJUST");
        JsonNode exchangeRow = ledger.get("records").get(0);
        assertThat(exchangeRow.get("changeAmount").asInt()).isEqualTo(-30);
        assertThat(exchangeRow.get("balanceAfter").asInt()).isEqualTo(70);
        assertThat(exchangeRow.get("description").asText()).contains("积分兑换");

        // 积分不足
        String poorToken = loginToken(registerUser(), "pass1234");
        expectError(post("/api/points/redemptions"), poorToken, 409, 40900,
                "积分不足，请先赚取更多积分", Map.of("rewardId", rewardId));

        // 奖励管理校验与禁用
        expectError(post("/api/admin/points/rewards"), adminToken, 400, 40000,
                "请选择兑换的优惠券", rewardBody("错误券奖励", "COUPON", null, null, 10, 1, 1, 0));
        expectError(post("/api/admin/points/rewards"), adminToken, 400, 40000,
                "请选择正确的奖励类型（优惠券或商品）",
                rewardBody("错误类型奖励", "OTHER", null, null, 10, 1, 1, 0));
        JsonNode disabled = okData(patch("/api/admin/points/rewards/" + rewardId + "/status"), adminToken,
                Map.of("status", "DISABLED"));
        assertThat(disabled.get("status").asText()).isEqualTo("DISABLED");
        String richUsername = registerUser();
        String richToken = loginToken(richUsername, "pass1234");
        okData(post("/api/admin/points/adjust"), adminToken,
                Map.of("username", richUsername, "points", 100, "reason", "测试兑换"));
        expectError(post("/api/points/redemptions"), richToken, 409, 40900,
                "该奖励暂未开放兑换，请选择其他奖励", Map.of("rewardId", rewardId));
    }

    @Test
    void couponRewardAllowsMultipleSameCouponsAndRespectsPeriodLimits() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = registerUser();
        String userToken = loginToken(username, "pass1234");
        okData(post("/api/admin/points/adjust"), adminToken,
                Map.of("username", username, "points", 500, "reason", "周期兑换测试积分"));

        long couponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("同券多张-" + suffix, "100.00", "10.00", 20)).get("id").asLong();
        // 先通过领券中心领一张，再积分兑换同款优惠券
        okData(post("/api/coupons/" + couponId + "/claim"), userToken, null);

        Map<String, Object> unlimitedReward = rewardBody("无限同券奖励-" + suffix, "COUPON", couponId, null,
                20, 5, 1, 1, "NONE");
        JsonNode reward = okData(post("/api/admin/points/rewards"), adminToken, unlimitedReward);
        long unlimitedRewardId = reward.get("id").asLong();
        assertThat(reward.get("limitPeriod").asText()).isEqualTo("NONE");

        // 已拥有同款优惠券仍可兑换，且可以连续兑换多张相同优惠券
        JsonNode first = okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", unlimitedRewardId));
        assertThat(first.get("redemption").get("status").asText()).isEqualTo("COMPLETED");
        assertThat(first.get("overview").get("balance").asInt()).isEqualTo(480);
        JsonNode second = okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", unlimitedRewardId));
        assertThat(second.get("overview").get("balance").asInt()).isEqualTo(460);

        JsonNode mine = okData(get("/api/coupons/mine"), userToken, null);
        long sameCouponCount = 0;
        for (JsonNode item : mine) {
            if (item.get("couponId").asLong() == couponId) {
                sameCouponCount++;
                assertThat(item.get("status").asText()).isEqualTo("UNUSED");
            }
        }
        assertThat(sameCouponCount).isEqualTo(3);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_coupons WHERE user_id = ? AND coupon_id = ?",
                Integer.class, userId(username), couponId)).isEqualTo(3);
        JsonNode unlimitedView = findById(okData(get("/api/points/rewards"), userToken, null), unlimitedRewardId);
        assertThat(unlimitedView.get("limitPeriod").asText()).isEqualTo("NONE");
        assertThat(unlimitedView.get("limitReached").asBoolean()).isFalse();
        assertThat(unlimitedView.get("available").asBoolean()).isTrue();

        // 每日限兑 1 次：当天第二次被拦截，跨天后恢复
        long dailyRewardId = okData(post("/api/admin/points/rewards"), adminToken,
                rewardBody("每日限兑奖励-" + suffix, "COUPON", couponId, null,
                        10, 5, 1, 2, "DAILY")).get("id").asLong();
        JsonNode dailyFirst = okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", dailyRewardId));
        long dailyRedemptionId = dailyFirst.get("redemption").get("id").asLong();
        expectError(post("/api/points/redemptions"), userToken, 409, 40900,
                "该奖励今日兑换次数已用完，请明天再来", Map.of("rewardId", dailyRewardId));
        JsonNode dailyView = findById(okData(get("/api/points/rewards"), userToken, null), dailyRewardId);
        assertThat(dailyView.get("periodRedeemedCount").asInt()).isEqualTo(1);
        assertThat(dailyView.get("limitReached").asBoolean()).isTrue();
        // 已达到当前周期兑换上限的奖励排在最后，未达上限奖励保持原有排序
        JsonNode sortedRewards = okData(get("/api/points/rewards"), userToken, null);
        assertThat(sortedRewards.get(0).get("id").asLong()).isEqualTo(unlimitedRewardId);
        assertThat(sortedRewards.get(sortedRewards.size() - 1).get("id").asLong()).isEqualTo(dailyRewardId);
        assertThat(sortedRewards.get(0).get("limitReached").asBoolean()).isFalse();
        assertThat(sortedRewards.get(sortedRewards.size() - 1).get("limitReached").asBoolean()).isTrue();
        jdbcTemplate.update("UPDATE points_redemptions SET created_at = DATE_SUB(NOW(3), INTERVAL 1 DAY) WHERE id = ?",
                dailyRedemptionId);
        JsonNode dailyNextDay = okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", dailyRewardId));
        assertThat(dailyNextDay.get("overview").get("balance").asInt()).isEqualTo(440);
        assertThat(okData(get("/api/points/redemptions?page=1&size=10"), userToken, null).get("total").asLong())
                .isEqualTo(4);

        // 每周限兑 1 次：本周第二次被拦截，跨周后恢复
        long weeklyRewardId = okData(post("/api/admin/points/rewards"), adminToken,
                rewardBody("每周限兑奖励-" + suffix, "COUPON", couponId, null,
                        10, 5, 1, 3, "WEEKLY")).get("id").asLong();
        JsonNode weeklyFirst = okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", weeklyRewardId));
        long weeklyRedemptionId = weeklyFirst.get("redemption").get("id").asLong();
        expectError(post("/api/points/redemptions"), userToken, 409, 40900,
                "该奖励本周兑换次数已用完，请下周再来", Map.of("rewardId", weeklyRewardId));
        JsonNode weeklyView = findById(okData(get("/api/points/rewards"), userToken, null), weeklyRewardId);
        assertThat(weeklyView.get("limitPeriod").asText()).isEqualTo("WEEKLY");
        assertThat(weeklyView.get("periodRedeemedCount").asInt()).isEqualTo(1);
        assertThat(weeklyView.get("limitReached").asBoolean()).isTrue();
        jdbcTemplate.update("UPDATE points_redemptions SET created_at = DATE_SUB(NOW(3), INTERVAL 8 DAY) WHERE id = ?",
                weeklyRedemptionId);
        JsonNode weeklyNextWeek = okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", weeklyRewardId));
        assertThat(weeklyNextWeek.get("overview").get("balance").asInt()).isEqualTo(420);

        // 非法兑换频率
        expectError(post("/api/admin/points/rewards"), adminToken, 400, 40000,
                "请选择正确的兑换频率（不限制、每日或每周）",
                rewardBody("非法频率-" + suffix, "COUPON", couponId, null, 10, 1, 1, 4, "MONTHLY"));

        // 先积分兑换同款券，不影响领券中心的活动券领取资格与已领取状态
        long campaignCouponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("先积分后领券-" + suffix, "100.00", "10.00", 20)).get("id").asLong();
        long reverseRewardId = okData(post("/api/admin/points/rewards"), adminToken,
                rewardBody("先积分后领券奖励-" + suffix, "COUPON", campaignCouponId, null,
                        10, 5, 1, 5, "DAILY")).get("id").asLong();
        okData(post("/api/points/redemptions"), userToken, Map.of("rewardId", reverseRewardId));
        JsonNode campaignBeforeClaim = okData(get("/api/coupons"), userToken, null);
        boolean claimedInCampaign = false;
        for (JsonNode item : campaignBeforeClaim) {
            if (item.get("id").asLong() == campaignCouponId) {
                claimedInCampaign = item.get("claimed").asBoolean();
                assertThat(item.get("claimState").asText()).isEqualTo("AVAILABLE");
            }
        }
        assertThat(claimedInCampaign).isFalse();
        JsonNode campaignClaimed = okData(post("/api/coupons/" + campaignCouponId + "/claim"), userToken, null);
        assertThat(campaignClaimed.get("couponId").asLong()).isEqualTo(campaignCouponId);
        JsonNode campaignAfterClaim = okData(get("/api/coupons"), userToken, null);
        for (JsonNode item : campaignAfterClaim) {
            if (item.get("id").asLong() == campaignCouponId) {
                assertThat(item.get("claimed").asBoolean()).isTrue();
                assertThat(item.get("claimState").asText()).isEqualTo("CLAIMED");
            }
        }
        long reverseHeld = 0;
        for (JsonNode item : okData(get("/api/coupons/mine"), userToken, null)) {
            if (item.get("couponId").asLong() == campaignCouponId) {
                reverseHeld++;
            }
        }
        assertThat(reverseHeld).isEqualTo(2);
        expectError(post("/api/coupons/" + campaignCouponId + "/claim"), userToken, 409, 40900,
                "你已经领取过这张优惠券了，请勿重复领取");
    }

    @Test
    void productRewardRedemptionRequiresAddressAndAdminShips() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "积分兑换分类");
        long productId = createPublishedProduct(adminToken, categoryId, "积分兑换商品-" + suffix, "39.90", 5);

        long rewardId = okData(post("/api/admin/points/rewards"), adminToken,
                rewardBody("积分兑换实物-" + suffix, "PRODUCT", null, productId, 20, 2, 2, 2)).get("id").asLong();
        JsonNode reward = okData(get("/api/admin/points/rewards?keyword=积分兑换实物-" + suffix), adminToken, null)
                .get("records").get(0);
        assertThat(reward.get("imageUrl").asText()).contains("example.com");
        assertThat(reward.get("targetName").asText()).isEqualTo("积分兑换商品-" + suffix);

        String username = registerUser();
        String userToken = loginToken(username, "pass1234");
        okData(post("/api/admin/points/adjust"), adminToken,
                Map.of("username", username, "points", 100, "reason", "测试实物兑换"));

        // 缺少收货信息
        expectError(post("/api/points/redemptions"), userToken, 400, 40000,
                "请填写完整的收货信息", Map.of("rewardId", rewardId));
        // 无效地址 ID
        expectError(post("/api/points/redemptions"), userToken, 404, 40400,
                "收货地址不存在，请重新选择", Map.of("rewardId", rewardId, "addressId", 99999999L));
        // 电话格式错误
        expectError(post("/api/points/redemptions"), userToken, 400, 40000,
                "请填写正确的联系电话（6-20 位数字、+、- 或空格）",
                Map.of("rewardId", rewardId, "receiverName", "张三", "receiverPhone", "abc",
                        "receiverAddress", "上海市测试路 1 号"));

        // 地址簿地址兑换
        JsonNode address = okData(post("/api/user/addresses"), userToken, Map.of(
                "receiverName", "李四",
                "receiverPhone", "13800138000",
                "receiverAddress", "上海市浦东新区积分路 88 号",
                "isDefault", true));
        JsonNode first = okData(post("/api/points/redemptions"), userToken,
                Map.of("rewardId", rewardId, "addressId", address.get("id").asLong()));
        assertThat(first.get("redemption").get("status").asText()).isEqualTo("PENDING_SHIPMENT");
        assertThat(first.get("redemption").get("receiverName").asText()).isEqualTo("李四");
        assertThat(first.get("redemption").get("receiverPhone").asText()).isEqualTo("13800138000");
        assertThat(first.get("redemption").get("receiverAddress").asText()).isEqualTo("上海市浦东新区积分路 88 号");
        assertThat(first.get("overview").get("balance").asInt()).isEqualTo(80);

        // 手动填写收货信息兑换第二件
        JsonNode second = okData(post("/api/points/redemptions"), userToken, Map.of(
                "rewardId", rewardId,
                "receiverName", "王五",
                "receiverPhone", "13900001111",
                "receiverAddress", "北京市朝阳区积分大厦 6 层"));
        assertThat(second.get("overview").get("balance").asInt()).isEqualTo(60);
        expectError(post("/api/points/redemptions"), userToken, 409, 40900,
                "该奖励今日兑换次数已用完，请明天再来", Map.of("rewardId", rewardId));

        JsonNode adminReward = okData(get("/api/admin/points/rewards?keyword=积分兑换实物-" + suffix),
                adminToken, null).get("records").get(0);
        assertThat(adminReward.get("stock").asInt()).isZero();
        assertThat(adminReward.get("exchangedCount").asInt()).isEqualTo(2);

        JsonNode myRedemptions = okData(get("/api/points/redemptions?page=1&size=10"), userToken, null);
        assertThat(myRedemptions.get("total").asLong()).isEqualTo(2);
        long redemptionId = myRedemptions.get("records").get(0).get("id").asLong();

        JsonNode adminRedemptions = okData(get("/api/admin/points/redemptions?page=1&size=10&status=PENDING_SHIPMENT&keyword=积分兑换实物-"
                + suffix), adminToken, null);
        assertThat(adminRedemptions.get("total").asLong()).isEqualTo(2);
        assertThat(adminRedemptions.get("records").get(0).get("username").asText()).isEqualTo(username);

        JsonNode shipped = okData(post("/api/admin/points/redemptions/" + redemptionId + "/ship"), adminToken, null);
        assertThat(shipped.get("status").asText()).isEqualTo("SHIPPED");
        assertThat(shipped.get("shippedAt").isNull()).isFalse();
        expectError(post("/api/admin/points/redemptions/" + redemptionId + "/ship"), adminToken,
                409, 40900, "该兑换记录当前不可发货，请刷新后重试");
        expectError(post("/api/admin/points/redemptions/99999999/ship"), adminToken,
                404, 40400, "兑换记录不存在，请刷新后重试");
        // 买家确认收货：仅本人已发货记录可确认一次
        String otherToken = loginToken(registerUser(), "pass1234");
        expectError(post("/api/points/redemptions/" + redemptionId + "/confirm"), otherToken,
                404, 40400, "兑换记录不存在，请刷新后重试");
        JsonNode confirmed = okData(post("/api/points/redemptions/" + redemptionId + "/confirm"),
                userToken, null);
        assertThat(confirmed.get("status").asText()).isEqualTo("RECEIVED");
        expectError(post("/api/points/redemptions/" + redemptionId + "/confirm"), userToken,
                409, 40900, "该兑换记录当前不可确认收货，请刷新后重试");
        JsonNode receivedPage = okData(get("/api/admin/points/redemptions?page=1&size=10&status=RECEIVED&keyword=积分兑换实物-"
                + suffix), adminToken, null);
        assertThat(receivedPage.get("total").asLong()).isEqualTo(1);
        assertThat(receivedPage.get("records").get(0).get("id").asLong()).isEqualTo(redemptionId);
    }

    @Test
    void adminRulesUpdateAndAdjustValidationWork() throws Exception {
        String adminToken = adminToken();
        JsonNode initialRules = okData(get("/api/admin/points/rules"), adminToken, null);
        assertThat(initialRules.get("orderPointsPerYuan").asInt()).isEqualTo(1);
        assertThat(initialRules.get("gameDailyLimit").asInt()).isEqualTo(1);

        Map<String, Object> newRules = new LinkedHashMap<>();
        newRules.put("orderPointsPerYuan", 2);
        newRules.put("checkinRewards", List.of(10, 20));
        newRules.put("gameRewards", List.of(3, 6));
        newRules.put("gameDailyLimit", 2);
        try {
            JsonNode updated = okData(put("/api/admin/points/rules"), adminToken, newRules);
            assertThat(updated.get("orderPointsPerYuan").asInt()).isEqualTo(2);
            assertThat(updated.get("checkinRewards").toString()).isEqualTo("[10,20]");
            assertThat(updated.get("gameRewards").toString()).isEqualTo("[3,6]");
            assertThat(updated.get("gameDailyLimit").asInt()).isEqualTo(2);

            String userToken = loginToken(registerUser(), "pass1234");
            JsonNode overview = okData(get("/api/points/overview"), userToken, null);
            assertThat(overview.get("orderPointsPerYuan").asInt()).isEqualTo(2);
            assertThat(overview.get("checkin").get("todayPoints").asInt()).isEqualTo(10);
            assertThat(overview.get("checkin").get("rewards").toString()).isEqualTo("[10,20]");
            assertThat(overview.get("game").get("remaining").asInt()).isEqualTo(2);
            JsonNode checkin = okData(post("/api/points/checkin"), userToken, null);
            assertThat(checkin.get("points").asInt()).isEqualTo(10);
            JsonNode spin1 = okData(post("/api/points/game/spin"), userToken, null);
            assertThat(spin1.get("rewardPoints").asInt()).isIn(3, 6);
            JsonNode spin2 = okData(post("/api/points/game/spin"), userToken, null);
            assertThat(spin2.get("overview").get("game").get("remaining").asInt()).isZero();
            expectError(post("/api/points/game/spin"), userToken, 409, 40900,
                    "今日抽奖次数已用完，请明天再来");
        } finally {
            Map<String, Object> defaults = new LinkedHashMap<>();
            defaults.put("orderPointsPerYuan", 1);
            defaults.put("checkinRewards", List.of(5, 5, 5, 5, 5, 5, 20));
            defaults.put("gameRewards", List.of(1, 2, 3, 4, 5, 6, 8, 10));
            defaults.put("gameDailyLimit", 1);
            okData(put("/api/admin/points/rules"), adminToken, defaults);
        }

        // 管理员手动调整校验
        String username = registerUser();
        String userToken = loginToken(username, "pass1234");
        JsonNode positive = okData(post("/api/admin/points/adjust"), adminToken,
                Map.of("username", username, "points", 50, "reason", "活动补发"));
        assertThat(positive.get("balance").asInt()).isEqualTo(50);
        JsonNode negative = okData(post("/api/admin/points/adjust"), adminToken,
                Map.of("username", username, "points", -20, "reason", "纠正发放"));
        assertThat(negative.get("balance").asInt()).isEqualTo(30);
        expectError(post("/api/admin/points/adjust"), adminToken, 400, 40000,
                "调整积分不能为 0，请填写正数或负数",
                Map.of("username", username, "points", 0, "reason", "无效调整"));
        expectError(post("/api/admin/points/adjust"), adminToken, 409, 40900,
                "积分余额不足，请重新选择",
                Map.of("username", username, "points", -100, "reason", "扣减过多"));
        expectError(post("/api/admin/points/adjust"), adminToken, 404, 40400,
                "用户不存在，请检查账号",
                Map.of("username", "no_such_user_xxx", "points", 10, "reason", "测试"));
        JsonNode ledger = okData(get("/api/points/ledger?page=1&size=10"), userToken, null);
        assertThat(ledger.get("total").asLong()).isEqualTo(2);
        assertThat(ledger.get("records").get(0).get("bizType").asText()).isEqualTo("ADMIN_ADJUST");
        assertThat(ledger.get("records").get(0).get("changeAmount").asInt()).isEqualTo(-20);
        assertThat(ledger.get("records").get(0).get("description").asText()).contains("纠正发放");
    }

    private Map<String, Object> rewardBody(String name, String type, Long couponId, Long productId,
                                           int pointsCost, int stock, int perUserLimit, int sortOrder) {
        return rewardBody(name, type, couponId, productId, pointsCost, stock, perUserLimit, sortOrder, "DAILY");
    }

    private Map<String, Object> rewardBody(String name, String type, Long couponId, Long productId,
                                           int pointsCost, int stock, int perUserLimit, int sortOrder,
                                           String limitPeriod) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("rewardType", type);
        body.put("couponId", couponId);
        body.put("productId", productId);
        body.put("pointsCost", pointsCost);
        body.put("stock", stock);
        body.put("perUserLimit", perUserLimit);
        body.put("limitPeriod", limitPeriod);
        body.put("sortOrder", sortOrder);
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
