package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.service.OrderPersistenceService;
import com.flashmall.order.service.OrderSubmissionTracker;
import com.flashmall.order.service.StaleReservationReconciler;
import com.flashmall.seckill.entity.SeckillActivity;
import com.flashmall.seckill.mapper.SeckillActivityMapper;
import com.flashmall.seckill.service.SeckillService;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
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
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {
        "flashmall.order.payment-timeout=8s",
        "flashmall.reconcile.enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers
class CouponIntegrationTest extends ApiTestSupport {

    @MockitoSpyBean
    private OrderPersistenceService orderPersistenceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StaleReservationReconciler staleReservationReconciler;

    @Autowired
    private OrderSubmissionTracker submissionTracker;

    @Autowired
    private SeckillService seckillService;

    @Autowired
    private SeckillActivityMapper seckillActivityMapper;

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

    @Test
    void couponScopeStackingAndOrderCouponsWork() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryA = createCategory(adminToken, "券分类A");
        long categoryB = createCategory(adminToken, "券分类B");
        long productA = createPublishedProduct(adminToken, categoryA, "分类A商品", "120.00", 50);
        long productB = createPublishedProduct(adminToken, categoryB, "分类B商品", "100.00", 50);
        long shopId = okData(get("/api/products/" + productA), null, null).get("shopId").asLong();
        long skuA = okData(get("/api/products/" + productA), null, null).get("skus").get(0).get("id").asLong();

        expectError(post("/api/admin/coupons"), adminToken, 400, 40000, "不支持的优惠券适用范围，请刷新后重试",
                couponBody("非法范围-" + suffix, "100.00", "10.00", 5, "UNKNOWN", null, false, false));
        expectError(post("/api/admin/coupons"), adminToken, 400, 40000, "请选择优惠券适用的分类",
                couponBody("缺分类-" + suffix, "100.00", "10.00", 5, "CATEGORY", null, false, false));
        expectError(post("/api/admin/coupons"), adminToken, 400, 40000, "所选适用商品不存在，请重新选择",
                couponBody("缺商品-" + suffix, "100.00", "10.00", 5, "PRODUCT", 99999999L, false, false));

        String categoryName = "分类券-" + suffix;
        String fullName = "全场可叠券-" + suffix;
        String productName = "商品券-" + suffix;
        String shopName = "店铺券-" + suffix;
        String exclusiveName = "独占券-" + suffix;
        String seckillExcludedName = "非秒杀券-" + suffix;
        String capNameA = "叠加封顶券A-" + suffix;
        String capNameB = "叠加封顶券B-" + suffix;
        JsonNode categoryCoupon = okData(post("/api/admin/coupons"), adminToken,
                couponBody(categoryName, "100.00", "20.00", 10, "CATEGORY", categoryA, true, false));
        assertThat(categoryCoupon.get("scopeType").asText()).isEqualTo("CATEGORY");
        assertThat(categoryCoupon.get("scopeName").asText()).contains("分类：");
        assertThat(categoryCoupon.get("stackable").asBoolean()).isTrue();
        long categoryCouponId = categoryCoupon.get("id").asLong();
        long fullCouponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(fullName, "200.00", "30.00", 10, "ALL", null, true, false)).get("id").asLong();
        long productCouponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(productName, "50.00", "10.00", 10, "PRODUCT", productB, true, false)).get("id").asLong();
        long shopCouponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(shopName, "100.00", "15.00", 10, "SHOP", shopId, true, false)).get("id").asLong();
        long exclusiveCouponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(exclusiveName, "100.00", "25.00", 10, "ALL", null, false, false)).get("id").asLong();
        long seckillExcludedId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(seckillExcludedName, "0.00", "5.00", 10, "ALL", null, true, true)).get("id").asLong();
        long capCouponAId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(capNameA, "100.00", "60.00", 10, "ALL", null, true, false)).get("id").asLong();
        long capCouponBId = okData(post("/api/admin/coupons"), adminToken,
                couponBody(capNameB, "100.00", "60.00", 10, "ALL", null, true, false)).get("id").asLong();

        List<Long> createdCouponIds = List.of(categoryCouponId, fullCouponId, productCouponId, shopCouponId,
                exclusiveCouponId, seckillExcludedId, capCouponAId, capCouponBId);
        String userToken = loginToken(registerUser(), "pass1234");
        Map<Long, Long> userCouponByCoupon = new LinkedHashMap<>();
        for (Long couponId : createdCouponIds) {
            long userCouponId = okData(post("/api/coupons/" + couponId + "/claim"), userToken, null)
                    .get("id").asLong();
            userCouponByCoupon.put(couponId, userCouponId);
        }
        long userCategoryCoupon = userCouponByCoupon.get(categoryCouponId);
        long userFullCoupon = userCouponByCoupon.get(fullCouponId);
        long userProductCoupon = userCouponByCoupon.get(productCouponId);
        long userShopCoupon = userCouponByCoupon.get(shopCouponId);
        long userExclusiveCoupon = userCouponByCoupon.get(exclusiveCouponId);
        long userSeckillExcluded = userCouponByCoupon.get(seckillExcludedId);
        long userCapA = userCouponByCoupon.get(capCouponAId);
        long userCapB = userCouponByCoupon.get(capCouponBId);

        List<Map<String, Object>> mixedItems = List.of(cartItem(productA, 1), cartItem(productB, 1));
        // 预览：分类券 + 全场可叠券 + 商品券 = 20 + 30 + 10 = 60，实付 160
        JsonNode preview = okData(post("/api/coupons/checkout/preview"), userToken,
                previewBody(mixedItems, null, List.of(userCategoryCoupon, userFullCoupon, userProductCoupon)));
        assertThat(preview.get("originalAmount").decimalValue()).isEqualByComparingTo("220.00");
        assertThat(preview.get("discountAmount").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(preview.get("payableAmount").decimalValue()).isEqualByComparingTo("160.00");
        assertThat(preview.get("maxStackable").asInt()).isEqualTo(3);
        assertThat(preview.get("appliedCoupons")).hasSize(3);
        assertThat(preview.get("appliedCoupons").findValuesAsText("couponName"))
                .containsExactly(categoryName, fullName, productName);
        assertThat(discountTexts(preview.get("appliedCoupons")))
                .containsExactly("20.00", "30.00", "10.00");
        JsonNode categoryPreview = findCheckoutCoupon(preview.get("coupons"), userCategoryCoupon);
        assertThat(categoryPreview.get("scopeName").asText()).contains("分类：");
        assertThat(categoryPreview.get("eligibleAmount").decimalValue()).isEqualByComparingTo("120.00");

        // 店铺券：适用范围为当前店铺，门槛 100，优惠 15
        JsonNode shopPreview = okData(post("/api/coupons/checkout/preview"), userToken,
                previewBody(mixedItems, null, List.of(userShopCoupon)));
        assertThat(shopPreview.get("discountAmount").decimalValue()).isEqualByComparingTo("15.00");
        assertThat(findCheckoutCoupon(shopPreview.get("coupons"), userShopCoupon).get("scopeType").asText())
                .isEqualTo("SHOP");

        // 不可叠加券与可叠加券不能同时使用
        expectError(post("/api/coupons/checkout/preview"), userToken, 400, 40000,
                "所选优惠券不可叠加，请仅保留一张优惠券",
                previewBody(mixedItems, null, List.of(userExclusiveCoupon, userCategoryCoupon)));
        expectError(post("/api/orders").header("Idempotency-Key", "coupon-mix-" + UUID.randomUUID()), userToken,
                400, 40000, "所选优惠券不可叠加，请仅保留一张优惠券",
                orderBodyMulti(mixedItems, List.of(userExclusiveCoupon, userCategoryCoupon), null));
        // 最多 3 张
        expectError(post("/api/coupons/checkout/preview"), userToken, 400, 40000,
                "每单最多叠加使用 3 张可叠加优惠券，请减少选择",
                previewBody(mixedItems, null,
                        List.of(userCategoryCoupon, userFullCoupon, userProductCoupon, userShopCoupon)));
        expectError(post("/api/orders").header("Idempotency-Key", "coupon-four-" + UUID.randomUUID()), userToken,
                400, 40000, "每单最多叠加使用 3 张可叠加优惠券，请减少选择",
                orderBodyMulti(mixedItems,
                        List.of(userCategoryCoupon, userFullCoupon, userProductCoupon, userShopCoupon), null));
        // 分类券用于不匹配的分类商品：门槛/范围不通过
        expectError(post("/api/coupons/checkout/preview"), userToken, 400, 40000,
                "所选优惠券不适用于当前订单商品，请重新选择",
                previewBody(List.of(cartItem(productB, 1)), null, List.of(userCategoryCoupon)));
        expectError(post("/api/orders").header("Idempotency-Key", "coupon-scope-" + UUID.randomUUID()), userToken,
                400, 40000, "所选优惠券不适用于当前订单商品，请重新选择",
                orderBodyMulti(List.of(cartItem(productB, 1)), List.of(userCategoryCoupon), null));

        // 叠加封顶：100 元商品两张满 100 减 60，合计封顶 100，实付 0；取消后两张券均释放
        JsonNode capPreview = okData(post("/api/coupons/checkout/preview"), userToken,
                previewBody(List.of(cartItem(productB, 1)), null, List.of(userCapA, userCapB)));
        assertThat(capPreview.get("discountAmount").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(capPreview.get("payableAmount").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(discountTexts(capPreview.get("appliedCoupons")))
                .containsExactly("60.00", "40.00");

        // 成功下单三张叠加券：订单与支付展示三张券明细
        JsonNode order = createOrderAndAwait(userToken,
                orderBodyMulti(mixedItems, List.of(userCategoryCoupon, userFullCoupon, userProductCoupon), null));
        long orderId = order.get("id").asLong();
        assertThat(order.get("originalAmount").decimalValue()).isEqualByComparingTo("220.00");
        assertThat(order.get("discountAmount").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("160.00");
        assertThat(order.get("couponName").asText()).isEqualTo(categoryName + "、" + fullName + "、" + productName);
        assertThat(order.get("coupons")).hasSize(3);
        assertThat(order.get("coupons").findValuesAsText("couponName"))
                .containsExactly(categoryName, fullName, productName);
        assertThat(discountTexts(order.get("coupons")))
                .containsExactly("20.00", "30.00", "10.00");
        Map<Long, String> mineByCoupon = new HashMap<>();
        for (JsonNode mineCoupon : okData(get("/api/coupons/mine"), userToken, null)) {
            mineByCoupon.put(mineCoupon.get("couponId").asLong(), mineCoupon.get("status").asText());
        }
        assertThat(mineByCoupon.get(categoryCouponId)).isEqualTo("LOCKED");
        assertThat(mineByCoupon.get(fullCouponId)).isEqualTo("LOCKED");
        assertThat(mineByCoupon.get(productCouponId)).isEqualTo("LOCKED");

        JsonNode payment = okData(post("/api/orders/" + orderId + "/pay"), userToken, null);
        assertThat(payment.get("amount").decimalValue()).isEqualByComparingTo("160.00");
        mineByCoupon.clear();
        for (JsonNode mineCoupon : okData(get("/api/coupons/mine"), userToken, null)) {
            mineByCoupon.put(mineCoupon.get("couponId").asLong(), mineCoupon.get("status").asText());
        }
        assertThat(mineByCoupon.get(categoryCouponId)).isEqualTo("USED");
        assertThat(mineByCoupon.get(fullCouponId)).isEqualTo("USED");
        assertThat(mineByCoupon.get(productCouponId)).isEqualTo("USED");
        expectError(post("/api/admin/coupons"), adminToken, 400, 40000, "满减券的优惠金额需小于使用门槛，请调整",
                couponBody("错误门槛券-" + suffix, "50.00", "50.00", 10));
        JsonNode adminRow = okData(get("/api/admin/coupons?keyword=" + categoryName), adminToken, null)
                .get("records").get(0);
        assertThat(adminRow.get("usedCount").asLong()).isEqualTo(1);
        assertThat(adminRow.get("scopeType").asText()).isEqualTo("CATEGORY");
        assertThat(adminRow.get("stackable").asBoolean()).isTrue();

        expectError(post("/api/orders").header("Idempotency-Key", "coupon-used-" + UUID.randomUUID()), userToken,
                409, 40900, "优惠券已被使用或暂不可用，请重新选择",
                orderBodyMulti(List.of(cartItem(productA, 1)), List.of(userCategoryCoupon), null));

        // 两张封顶券下单后取消，均返还
        JsonNode capOrder = createOrderAndAwait(userToken,
                orderBodyMulti(List.of(cartItem(productB, 1)), List.of(userCapA, userCapB), null));
        assertThat(capOrder.get("discountAmount").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(capOrder.get("totalAmount").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(capOrder.get("coupons")).hasSize(2);
        JsonNode cancelled = okData(post("/api/orders/" + capOrder.get("id").asLong() + "/cancel"), userToken, null);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        mineByCoupon.clear();
        for (JsonNode mineCoupon : okData(get("/api/coupons/mine"), userToken, null)) {
            mineByCoupon.put(mineCoupon.get("couponId").asLong(), mineCoupon.get("status").asText());
        }
        assertThat(mineByCoupon.get(capCouponAId)).isEqualTo("UNUSED");
        assertThat(mineByCoupon.get(capCouponBId)).isEqualTo("UNUSED");
        JsonNode capReusePreview = okData(post("/api/coupons/checkout/preview"), userToken,
                previewBody(List.of(cartItem(productB, 1)), null, List.of(userCapA)));
        assertThat(capReusePreview.get("discountAmount").decimalValue()).isEqualByComparingTo("60.00");

        // 排除秒杀的券：秒杀订单不可用
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Map<String, Object> seckillBody = new LinkedHashMap<>();
        seckillBody.put("name", "券秒杀活动-" + suffix);
        seckillBody.put("productId", productA);
        seckillBody.put("skuId", skuA);
        seckillBody.put("seckillPrice", new BigDecimal("79.00"));
        seckillBody.put("totalQuantity", 5);
        seckillBody.put("perUserLimit", 1);
        seckillBody.put("startTime", now.minusHours(1).format(formatter));
        seckillBody.put("endTime", now.plusDays(1).format(formatter));
        seckillBody.put("description", "测试秒杀券排除");
        long seckillId = okData(post("/api/admin/seckill/activities"), adminToken, seckillBody).get("id").asLong();
        JsonNode seckillPreview = okData(post("/api/coupons/checkout/preview"), userToken,
                previewBody(List.of(Map.of("productId", productA, "skuId", skuA, "quantity", 1)),
                        seckillId, List.of()));
        JsonNode excludedView = findCheckoutCoupon(seckillPreview.get("coupons"), userSeckillExcluded);
        assertThat(excludedView.get("usable").asBoolean()).isFalse();
        assertThat(excludedView.get("unusableReason").asText()).isEqualTo("该优惠券不适用于秒杀订单");
        int stockBeforeSeckillAttempt = okData(get("/api/products/" + productA), null, null)
                .get("skus").get(0).get("stock").asInt();
        expectError(post("/api/orders").header("Idempotency-Key", "coupon-seckill-" + UUID.randomUUID()), userToken,
                400, 40000, "该优惠券不适用于秒杀订单，请重新选择",
                orderBodyMulti(List.of(cartItem(productA, 1)), List.of(userSeckillExcluded), seckillId));
        assertThat(okData(get("/api/products/" + productA), null, null).get("skus").get(0).get("stock").asInt())
                .isEqualTo(stockBeforeSeckillAttempt);

        // 试算与下单共用校验：下架商品、库存不足、无效规格、秒杀超限购
        String offShelfName = "下架商品-" + suffix;
        long offShelfProductId = createPublishedProduct(adminToken, categoryA, offShelfName, "30.00", 5);
        okData(patch("/api/admin/products/" + offShelfProductId + "/status"), adminToken,
                Map.of("status", "OFF_SHELF"));
        expectError(post("/api/coupons/checkout/preview"), userToken, 409, 40900,
                "「" + offShelfName + "」已下架，请选择其他商品",
                previewBody(List.of(Map.of("productId", offShelfProductId, "quantity", 1)), null, List.of()));
        expectError(post("/api/coupons/checkout/preview"), userToken, 409, 40900,
                "「分类A商品」库存不足，请调整购买数量后再试",
                previewBody(List.of(cartItem(productA, 9999)), null, List.of()));
        expectError(post("/api/coupons/checkout/preview"), userToken, 409, 40900,
                "所选商品规格不存在或已下架，请刷新后重试",
                previewBody(List.of(Map.of("productId", productA, "skuId", 99999999L, "quantity", 1)),
                        null, List.of()));
        expectError(post("/api/coupons/checkout/preview"), userToken, 400, 40000,
                "每人限购 1 件，请调整购买数量",
                previewBody(List.of(Map.of("productId", productA, "skuId", skuA, "quantity", 2)),
                        seckillId, List.of()));
    }

    @Test
    void longCouponNamesPersistInStackedOrderAndTimeoutReleasesAllCoupons() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "长券名分类");
        long productId = createPublishedProduct(adminToken, categoryId, "长券名商品", "300.00", 5);
        String userToken = loginToken(registerUser(), "pass1234");

        List<String> names = List.of(
                "长券甲" + "测".repeat(97),
                "长券乙" + "测".repeat(97),
                "长券丙" + "测".repeat(97));
        assertThat(names).allSatisfy(name -> assertThat(name).hasSize(100));
        List<Long> userCouponIds = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            long couponId = okData(post("/api/admin/coupons"), adminToken,
                    couponBody(names.get(i), "0.00", String.valueOf(i + 1) + ".00",
                            10, "ALL", null, true, false)).get("id").asLong();
            userCouponIds.add(okData(post("/api/coupons/" + couponId + "/claim"), userToken, null)
                    .get("id").asLong());
        }

        JsonNode order = createOrderAndAwait(userToken,
                orderBodyMulti(List.of(cartItem(productId, 1)), userCouponIds, null));
        long orderId = order.get("id").asLong();
        String joinedName = String.join("、", names);
        assertThat(joinedName).hasSize(302);
        assertThat(order.get("couponName").asText()).isEqualTo(joinedName);
        assertThat(order.get("discountAmount").decimalValue()).isEqualByComparingTo("6.00");
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("294.00");
        assertThat(order.get("coupons")).hasSize(3);
        assertThat(order.get("coupons").findValuesAsText("couponName")).containsExactlyElementsOf(names);

        Map<Long, String> statusByUserCoupon = couponStatuses(userToken);
        assertThat(userCouponIds).allSatisfy(id -> assertThat(statusByUserCoupon.get(id)).isEqualTo("LOCKED"));

        JsonNode timedOut = awaitOrderStatus(userToken, orderId, "CANCELLED", 20_000);
        assertThat(timedOut).as("stacked coupon order should be cancelled after payment timeout").isNotNull();
        assertThat(timedOut.get("cancelReason").asText()).isEqualTo("超时未支付");
        Map<Long, String> released = couponStatuses(userToken);
        assertThat(userCouponIds).allSatisfy(id -> assertThat(released.get(id)).isEqualTo("UNUSED"));
    }

    @Test
    void claimedCouponRuleFieldsAreLockedButOtherFieldsRemainEditable() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "锁定规则分类");
        String name = "锁定规则券-" + suffix;
        Map<String, Object> createBody = couponBody(name, "100.00", "20.00", 10, "CATEGORY", categoryId, false, false);
        long couponId = okData(post("/api/admin/coupons"), adminToken, createBody).get("id").asLong();
        String userToken = loginToken(registerUser(), "pass1234");
        okData(post("/api/coupons/" + couponId + "/claim"), userToken, null);

        Map<String, Object> changeStackable = couponBody(name, "100.00", "20.00", 10,
                "CATEGORY", categoryId, true, false);
        expectError(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/coupons/" + couponId), adminToken, 400, 40000,
                "优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券", changeStackable);
        Map<String, Object> changeExclude = couponBody(name, "100.00", "20.00", 10,
                "CATEGORY", categoryId, false, true);
        expectError(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/coupons/" + couponId), adminToken, 400, 40000,
                "优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券", changeExclude);
        Map<String, Object> changeScope = couponBody(name, "100.00", "20.00", 10,
                "ALL", null, false, false);
        expectError(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/admin/coupons/" + couponId), adminToken, 400, 40000,
                "优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券", changeScope);

        Map<String, Object> editOther = couponBody(name, "100.00", "20.00", 12,
                "CATEGORY", categoryId, false, false);
        editOther.put("description", "规则不变，仅更新说明与数量");
        JsonNode updated = okData(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/admin/coupons/" + couponId), adminToken, editOther);
        assertThat(updated.get("description").asText()).isEqualTo("规则不变，仅更新说明与数量");
        assertThat(updated.get("totalQuantity").asInt()).isEqualTo(12);
        assertThat(updated.get("scopeType").asText()).isEqualTo("CATEGORY");
        assertThat(updated.get("stackable").asBoolean()).isFalse();

        // 未被领取的券仍可调整规则
        long unclaimedId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("未领取可改规则券-" + suffix, "100.00", "20.00", 10,
                        "ALL", null, false, false)).get("id").asLong();
        JsonNode editedUnclaimed = okData(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/admin/coupons/" + unclaimedId), adminToken,
                couponBody("未领取可改规则券-" + suffix, "100.00", "20.00", 10,
                        "ALL", null, true, true));
        assertThat(editedUnclaimed.get("stackable").asBoolean()).isTrue();
        assertThat(editedUnclaimed.get("excludeSeckill").asBoolean()).isTrue();

        JsonNode filtered = okData(get("/api/admin/coupons?scopeType=CATEGORY&stackable=false&keyword=" + name),
                adminToken, null);
        assertThat(filtered.get("total").asLong()).isEqualTo(1);
        assertThat(filtered.get("records").get(0).get("id").asLong()).isEqualTo(couponId);
        JsonNode wrongScope = okData(get("/api/admin/coupons?scopeType=ALL&keyword=" + name),
                adminToken, null);
        assertThat(wrongScope.get("total").asLong()).isZero();
        JsonNode stackableFiltered = okData(get("/api/admin/coupons?scopeType=ALL&stackable=true&keyword="
                + "未领取可改规则券-" + suffix), adminToken, null);
        assertThat(stackableFiltered.get("total").asLong()).isEqualTo(1);
        expectError(get("/api/admin/coupons?scopeType=BAD"), adminToken, 400, 40000,
                "不支持的优惠券适用范围，请刷新后重试");
    }

    @Test
    void persistenceFailureReleasesAllStackedCouponsAndRestoresStock() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "落库失败分类");
        long productId = createPublishedProduct(adminToken, categoryId, "落库失败商品", "50.00", 5);
        String userToken = loginToken(registerUser(), "pass1234");
        List<Long> userCouponIds = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            long couponId = okData(post("/api/admin/coupons"), adminToken,
                    couponBody("落库失败可叠券" + i + "-" + suffix, "0.00", "1.00", 10,
                            "ALL", null, true, false)).get("id").asLong();
            userCouponIds.add(okData(post("/api/coupons/" + couponId + "/claim"), userToken, null)
                    .get("id").asLong());
        }
        doThrow(new IllegalStateException("simulated order persistence failure"))
                .when(orderPersistenceService).createFromMessage(any());
        try {
            String idempotencyKey = "persist-fail-" + UUID.randomUUID();
            JsonNode accepted = okData(post("/api/orders").header("Idempotency-Key", idempotencyKey),
                    userToken, orderBodyMulti(List.of(cartItem(productId, 1)), userCouponIds, null));
            String orderNo = accepted.get("orderNo").asText();

            String failureMessage = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (System.nanoTime() < deadline) {
                var result = mockMvc.perform(get("/api/orders/submissions/" + orderNo)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                        .andReturn();
                JsonNode json = objectMapper.readTree(
                        result.getResponse().getContentAsString(StandardCharsets.UTF_8));
                if (result.getResponse().getStatus() == 409) {
                    assertThat(json.get("code").asInt()).isEqualTo(40900);
                    failureMessage = json.get("message").asText();
                    break;
                }
                Thread.sleep(150);
            }
            assertThat(failureMessage).isEqualTo("下单失败，请稍后重试");
            Map<Long, String> statuses = couponStatuses(userToken);
            assertThat(userCouponIds).allSatisfy(id -> assertThat(statuses.get(id)).isEqualTo("UNUSED"));
            assertThat(okData(get("/api/products/" + productId), null, null)
                    .get("skus").get(0).get("stock").asInt()).isEqualTo(5);
        } finally {
            Mockito.reset(orderPersistenceService);
        }
    }

    @Test
    void staleUnpersistedReservationsAreReconciled() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "对账分类");
        long productId = createPublishedProduct(adminToken, categoryId, "对账商品-" + suffix, "60.00", 5);
        JsonNode productDetail = okData(get("/api/products/" + productId), null, null);
        long skuId = productDetail.get("skus").get(0).get("id").asLong();
        String username = registerUser();
        String userToken = loginToken(username, "pass1234");
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
        assertThat(userId).isNotNull();

        // 孤儿锁券 + 卡在 QUEUED 的提交状态 + 幂等键
        long couponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("对账券-" + suffix, "0.00", "5.00", 10)).get("id").asLong();
        long userCouponId = okData(post("/api/coupons/" + couponId + "/claim"), userToken, null)
                .get("id").asLong();
        String orphanOrderNo = "FM-ORPHAN-" + suffix;
        jdbcTemplate.update("UPDATE user_coupons SET status = 'LOCKED', locked_order_no = ?, "
                        + "order_id = NULL, updated_at = ? WHERE id = ?",
                orphanOrderNo, Timestamp.valueOf(LocalDateTime.now().minusHours(1)), userCouponId);
        String idemKey = "reconcile-" + suffix;
        String idemToken = "reconcile-token-" + suffix;
        assertThat(submissionTracker.acquire(userId, idemKey, idemToken, orphanOrderNo).acquired()).isTrue();
        submissionTracker.initSubmission(orphanOrderNo, userId, idemKey, idemToken);

        // 孤儿秒杀预留
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Map<String, Object> seckillBody = new LinkedHashMap<>();
        seckillBody.put("name", "对账秒杀-" + suffix);
        seckillBody.put("productId", productId);
        seckillBody.put("skuId", skuId);
        seckillBody.put("seckillPrice", new BigDecimal("39.00"));
        seckillBody.put("totalQuantity", 5);
        seckillBody.put("perUserLimit", 1);
        seckillBody.put("startTime", now.minusHours(1).format(formatter));
        seckillBody.put("endTime", now.plusDays(1).format(formatter));
        seckillBody.put("description", "对账测试秒杀");
        long seckillId = okData(post("/api/admin/seckill/activities"), adminToken, seckillBody).get("id").asLong();
        SeckillActivity activity = seckillActivityMapper.selectById(seckillId);
        String orphanSeckillOrderNo = "FM-SECKILL-ORPHAN-" + suffix;
        seckillService.reserveForOrder(userId, activity, 1, orphanSeckillOrderNo);
        jdbcTemplate.update("UPDATE seckill_orders SET updated_at = ? WHERE order_no = ?",
                Timestamp.valueOf(LocalDateTime.now().minusHours(1)), orphanSeckillOrderNo);

        // 未过期的锁券不应被任务释放
        long freshCouponId = okData(post("/api/admin/coupons"), adminToken,
                couponBody("新鲜锁券-" + suffix, "0.00", "3.00", 10)).get("id").asLong();
        long freshUserCouponId = okData(post("/api/coupons/" + freshCouponId + "/claim"), userToken, null)
                .get("id").asLong();
        String freshOrderNo = "FM-FRESH-" + suffix;
        jdbcTemplate.update("UPDATE user_coupons SET status = 'LOCKED', locked_order_no = ?, "
                        + "order_id = NULL, updated_at = ? WHERE id = ?",
                freshOrderNo, Timestamp.valueOf(LocalDateTime.now()), freshUserCouponId);

        int released = staleReservationReconciler.reconcileStaleReservations();
        assertThat(released).isEqualTo(2);

        Map<String, Object> orphanCoupon = jdbcTemplate.queryForMap(
                "SELECT status, locked_order_no, order_id FROM user_coupons WHERE id = ?", userCouponId);
        assertThat(orphanCoupon.get("status")).isEqualTo("UNUSED");
        assertThat(orphanCoupon.get("locked_order_no")).isNull();
        assertThat(orphanCoupon.get("order_id")).isNull();
        expectError(get("/api/orders/submissions/" + orphanOrderNo), userToken, 409, 40900,
                "订单创建超时，请重新下单");
        OrderSubmissionTracker.IdempotencyAcquisition reacquired =
                submissionTracker.acquire(userId, idemKey, "reconcile-new", "FM-NEW-" + suffix);
        assertThat(reacquired.acquired()).isTrue();
        submissionTracker.releaseIdempotency(userId, idemKey, "reconcile-new", "FM-NEW-" + suffix);

        Map<String, Object> seckillOrder = jdbcTemplate.queryForMap(
                "SELECT status, order_id FROM seckill_orders WHERE order_no = ?", orphanSeckillOrderNo);
        assertThat(seckillOrder.get("status")).isEqualTo("RELEASED");
        assertThat(seckillOrder.get("order_id")).isNull();
        assertThat(jdbcTemplate.queryForObject("SELECT claimed_count FROM seckill_activities WHERE id = ?",
                Integer.class, seckillId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT used_quantity FROM seckill_user_quotas WHERE activity_id = ? AND user_id = ?",
                Integer.class, seckillId, userId)).isZero();

        Map<String, Object> freshCoupon = jdbcTemplate.queryForMap(
                "SELECT status, locked_order_no FROM user_coupons WHERE id = ?", freshUserCouponId);
        assertThat(freshCoupon.get("status")).isEqualTo("LOCKED");
        assertThat(freshCoupon.get("locked_order_no")).isEqualTo(freshOrderNo);
    }

    private Map<Long, String> couponStatuses(String userToken) throws Exception {
        Map<Long, String> statuses = new HashMap<>();
        for (JsonNode coupon : okData(get("/api/coupons/mine"), userToken, null)) {
            statuses.put(coupon.get("id").asLong(), coupon.get("status").asText());
        }
        return statuses;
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

    private Map<String, Object> couponBody(String name, String threshold, String discount, int totalQuantity,
                                           String scopeType, Long scopeId, boolean stackable, boolean excludeSeckill) {
        Map<String, Object> body = couponBody(name, threshold, discount, totalQuantity);
        body.put("scopeType", scopeType);
        body.put("scopeId", scopeId);
        body.put("stackable", stackable);
        body.put("excludeSeckill", excludeSeckill);
        return body;
    }

    private Map<String, Object> previewBody(List<Map<String, Object>> items, Long seckillId,
                                            List<Long> selectedUserCouponIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("seckillId", seckillId);
        body.put("selectedUserCouponIds", selectedUserCouponIds);
        return body;
    }

    private Map<String, Object> orderBodyMulti(List<Map<String, Object>> items, List<Long> userCouponIds,
                                               Long seckillId) {
        Map<String, Object> body = orderBody(items, null);
        body.remove("userCouponId");
        body.put("userCouponIds", userCouponIds);
        body.put("seckillId", seckillId);
        return body;
    }

    private List<String> discountTexts(JsonNode array) {
        List<String> result = new ArrayList<>();
        for (JsonNode item : array) {
            result.add(item.get("discountAmount").decimalValue()
                    .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        }
        return result;
    }

    private JsonNode findCheckoutCoupon(JsonNode array, long userCouponId) {
        for (JsonNode item : array) {
            if (item.get("userCouponId").asLong() == userCouponId) {
                return item;
            }
        }
        return null;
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
