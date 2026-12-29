package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.aftersale.service.OrderReturnService;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class OrderReturnIntegrationTest extends ApiTestSupport {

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
        registry.add("spring.rabbitmq.port", () -> RABBIT.getAmqpPort());
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
        registry.add("flashmall.upload.dir",
                () -> System.getProperty("java.io.tmpdir") + "/flashmall-test-uploads");
    }

    @Autowired
    private OrderReturnService orderReturnService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void returnLifecycleRefundStockSalesPointsAndPermissions() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "退货分类-" + suffix);

        String seller1Username = "ret_s1_" + suffix;
        String shopName = "退货测试店铺-" + suffix;
        okData(post("/api/admin/sellers"), adminToken, sellerBody(seller1Username, shopName));
        String seller1Token = loginToken(seller1Username, "pass1234");
        long productId = createSellerPublishedProduct(seller1Token, categoryId,
                "退货测试商品-" + suffix, "10.00", 10);
        String seller2Username = "ret_s2_" + suffix;
        okData(post("/api/admin/sellers"), adminToken,
                sellerBody(seller2Username, "其他退货店铺-" + suffix));
        String seller2Token = loginToken(seller2Username, "pass1234");

        String buyerUsername = registerUser();
        String buyerToken = loginToken(buyerUsername, "pass1234");
        String otherBuyerToken = loginToken(registerUser(), "pass1234");

        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Map<String, Object> coupon = new LinkedHashMap<>();
        coupon.put("name", "退货测试满减券-" + suffix);
        coupon.put("thresholdAmount", new BigDecimal("0.00"));
        coupon.put("discountAmount", new BigDecimal("10.00"));
        coupon.put("totalQuantity", 10);
        coupon.put("claimStart", now.minusHours(1).format(formatter));
        coupon.put("claimEnd", now.plusDays(2).format(formatter));
        coupon.put("validStart", now.minusHours(1).format(formatter));
        coupon.put("validEnd", now.plusDays(3).format(formatter));
        coupon.put("description", "退货测试券");
        coupon.put("scopeType", "ALL");
        coupon.put("stackable", true);
        coupon.put("excludeSeckill", false);
        long couponId = okData(post("/api/admin/coupons"), adminToken, coupon).get("id").asLong();
        long userCouponId = okData(post("/api/coupons/" + couponId + "/claim"), buyerToken, null)
                .get("id").asLong();

        Map<String, Object> orderRequest = orderBody(List.of(cartItem(productId, 3)));
        orderRequest.put("shopCoupons", List.of(
                Map.of("shopId", shopIdOfProduct(productId), "userCouponIds", List.of(userCouponId))));
        JsonNode order = createOrderAndAwait(buyerToken, orderRequest);
        long orderId = order.get("id").asLong();
        String orderNo = order.get("orderNo").asText();
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(order.get("discountAmount").decimalValue()).isEqualByComparingTo("10.00");
        long subOrderId = order.get("subOrders").get(0).get("id").asLong();
        long itemId = order.get("items").get(0).get("id").asLong();
        assertThat(order.get("items").get(0).get("returnableQuantity").asInt()).isEqualTo(3);
        assertThat(stockOfProduct(productId)).isEqualTo(7);

        okData(post("/api/orders/" + orderId + "/pay"), buyerToken, null);
        assertThat(stockOfProduct(productId)).isEqualTo(7);
        assertThat(salesOfProduct(productId)).isEqualTo(3);
        assertThat(pointsBalance(buyerToken)).isEqualTo(20);

        // 未发货不可申请退货
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                409, 40900, "仅已发货或已完成订单的商品可申请退货",
                Map.of("quantity", 1, "reason", "商品质量问题"));

        JsonNode shipped = okData(post("/api/seller/orders/" + subOrderId + "/ship"), seller1Token, null);
        assertThat(shipped.get("status").asText()).isEqualTo("SHIPPED");

        // 首次申请数量超过购买数量
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                409, 40900, "申请退货数量超过可退数量，最多还可退 3 件",
                Map.of("quantity", 4, "reason", "商品质量问题"));
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), otherBuyerToken,
                404, 40400, "订单不存在",
                Map.of("quantity", 1, "reason", "商品质量问题"));

        // R1：申请后买家撤销（待审核状态可撤销）
        JsonNode r1 = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                Map.of("quantity", 1, "reason", "商品质量问题", "description", "屏幕有划痕"));
        long r1Id = r1.get("id").asLong();
        assertThat(r1.get("returnNo").asText()).startsWith("RT");
        assertThat(r1.get("status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(r1.get("shopName").asText()).isEqualTo(shopName);
        assertThat(r1.get("refundAmount").decimalValue()).isEqualByComparingTo("6.67");
        assertThat(orderItemReturnable(buyerToken, orderId, itemId)).isEqualTo(2);
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                409, 40900, "申请退货数量超过可退数量，最多还可退 2 件",
                Map.of("quantity", 3, "reason", "商品质量问题"));
        JsonNode cancelled = okData(post("/api/returns/" + r1Id + "/cancel"), buyerToken, null);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancelledAt").isNull()).isFalse();
        assertThat(okData(post("/api/returns/" + r1Id + "/cancel"), buyerToken, null)
                .get("status").asText()).isEqualTo("CANCELLED");
        assertThat(orderItemReturnable(buyerToken, orderId, itemId)).isEqualTo(3);

        // R2：卖家拒绝（跨店卖家不可操作）
        JsonNode r2 = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                Map.of("quantity", 1, "reason", "拍错/多拍/不想要"));
        long r2Id = r2.get("id").asLong();
        expectError(get("/api/seller/returns/" + r2Id), seller2Token, 404, 40400, "退货申请不存在");
        expectError(post("/api/seller/returns/" + r2Id + "/approve"), seller2Token,
                404, 40400, "退货申请不存在");
        expectError(post("/api/seller/returns/" + r2Id + "/reject"), seller2Token,
                404, 40400, "退货申请不存在", Map.of("reason", "不是我的店铺"));
        expectError(get("/api/seller/returns"), buyerToken, 403, 40300, "无权限执行该操作");
        expectError(get("/api/seller/returns"), adminToken, 403, 40300, "无权限执行该操作");
        expectError(get("/api/admin/returns"), buyerToken, 403, 40300, "无权限执行该操作");
        expectError(get("/api/returns?status=UNKNOWN"), buyerToken, 400, 40000, "不支持的退货状态: UNKNOWN");
        assertThat(okData(get("/api/seller/returns?page=1&size=10"), seller2Token, null)
                .get("total").asLong()).isZero();
        assertThat(okData(get("/api/seller/returns?page=1&size=10&status=PENDING_REVIEW&keyword=NO_SUCH_RETURN"),
                seller1Token, null).get("total").asLong()).isZero();
        assertThat(okData(get("/api/seller/returns?page=1&size=10&status=PENDING_REVIEW&keyword="
                + r2.get("returnNo").asText()), seller1Token, null).get("total").asLong()).isEqualTo(1);
        JsonNode rejected = okData(post("/api/seller/returns/" + r2Id + "/reject"), seller1Token,
                Map.of("reason", "商品已使用影响二次销售"));
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("rejectReason").asText()).isEqualTo("商品已使用影响二次销售");
        assertThat(rejected.get("rejectedAt").isNull()).isFalse();
        assertThat(okData(post("/api/seller/returns/" + r2Id + "/reject"), seller1Token,
                Map.of("reason", "再次拒绝")).get("status").asText()).isEqualTo("REJECTED");
        assertThat(orderItemReturnable(buyerToken, orderId, itemId)).isEqualTo(3);
        expectError(post("/api/returns/" + r2Id + "/cancel"), buyerToken,
                409, 40900, "当前退货申请状态不可取消");

        // R3：标准退货退款流程（部分数量），并验证步骤约束
        JsonNode r3 = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                Map.of("quantity", 1, "reason", "商品质量问题"));
        long r3Id = r3.get("id").asLong();
        expectError(post("/api/returns/" + r3Id + "/ship"), buyerToken,
                409, 40900, "仅审核通过的退货申请可填写退货物流",
                Map.of("logisticsCompany", "顺丰速运", "logisticsNo", "SF-R3"));
        JsonNode approved = okData(post("/api/seller/returns/" + r3Id + "/approve"), seller1Token, null);
        assertThat(approved.get("status").asText()).isEqualTo("APPROVED");
        assertThat(approved.get("reviewedAt").isNull()).isFalse();
        assertThat(okData(post("/api/seller/returns/" + r3Id + "/approve"), seller1Token, null)
                .get("status").asText()).isEqualTo("APPROVED");
        expectError(post("/api/seller/returns/" + r3Id + "/receive"), seller1Token,
                409, 40900, "仅买家已寄回的退货申请可确认收货退款");
        JsonNode returning = okData(post("/api/returns/" + r3Id + "/ship"), buyerToken,
                Map.of("logisticsCompany", "顺丰速运", "logisticsNo", "SF-R3"));
        assertThat(returning.get("status").asText()).isEqualTo("RETURNING");
        assertThat(returning.get("returnLogisticsNo").asText()).isEqualTo("SF-R3");
        assertThat(returning.get("returnedAt").isNull()).isFalse();
        expectError(post("/api/returns/" + r3Id + "/cancel"), buyerToken,
                409, 40900, "当前退货申请状态不可取消");
        JsonNode completedR3 = okData(post("/api/seller/returns/" + r3Id + "/receive"), seller1Token, null);
        assertThat(completedR3.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(completedR3.get("refundAmount").decimalValue()).isEqualByComparingTo("6.67");
        assertThat(completedR3.get("pointsDeducted").asInt()).isEqualTo(6);
        assertThat(completedR3.get("completedAt").isNull()).isFalse();
        assertThat(okData(post("/api/seller/returns/" + r3Id + "/receive"), seller1Token, null)
                .get("refundAmount").decimalValue()).isEqualByComparingTo("6.67");
        assertThat(stockOfProduct(productId)).isEqualTo(8);
        assertThat(salesOfProduct(productId)).isEqualTo(2);
        assertThat(pointsBalance(buyerToken)).isEqualTo(14);
        JsonNode orderAfterR3 = okData(get("/api/orders/" + orderId), buyerToken, null);
        assertThat(orderAfterR3.get("refundedAmount").decimalValue()).isEqualByComparingTo("6.67");
        assertThat(orderAfterR3.get("subOrders").get(0).get("refundedAmount").decimalValue())
                .isEqualByComparingTo("6.67");
        assertThat(orderAfterR3.get("items").get(0).get("refundedQuantity").asInt()).isEqualTo(1);
        assertThat(orderAfterR3.get("items").get(0).get("returnableQuantity").asInt()).isEqualTo(2);

        // R4/R5：继续退完剩余 2 件，尾差校准后累计退款等于商品实付 20.00，返分全部扣回
        completeReturn(buyerToken, seller1Token, orderId, itemId, 4, "6.67", 1, 9, 7);
        JsonNode last = completeReturn(buyerToken, seller1Token, orderId, itemId, 5, "6.66", 0, 10, 0);
        assertThat(last.get("pointsDeducted").asInt()).isEqualTo(7);
        JsonNode finalOrder = okData(get("/api/orders/" + orderId), buyerToken, null);
        assertThat(finalOrder.get("refundedAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(finalOrder.get("subOrders").get(0).get("refundedAmount").decimalValue())
                .isEqualByComparingTo("20.00");
        assertThat(finalOrder.get("items").get(0).get("refundedQuantity").asInt()).isEqualTo(3);
        assertThat(finalOrder.get("items").get(0).get("returnableQuantity").asInt()).isZero();
        assertThat(stockOfProduct(productId)).isEqualTo(10);
        assertThat(salesOfProduct(productId)).isZero();
        assertThat(pointsBalance(buyerToken)).isZero();
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                409, 40900, "该商品已全部申请退货，无法重复申请",
                Map.of("quantity", 1, "reason", "商品质量问题"));

        // 列表、筛选、详情与管理员只读视图
        JsonNode myReturns = okData(get("/api/returns?page=1&size=10"), buyerToken, null);
        assertThat(myReturns.get("total").asLong()).isEqualTo(5);
        JsonNode completedPage = okData(get("/api/returns?page=1&size=10&status=COMPLETED"), buyerToken, null);
        assertThat(completedPage.get("total").asLong()).isEqualTo(3);
        JsonNode sellerCompleted = okData(get("/api/seller/returns?status=COMPLETED&keyword=" + orderNo),
                seller1Token, null);
        assertThat(sellerCompleted.get("total").asLong()).isEqualTo(3);
        assertThat(sellerCompleted.get("records").get(0).get("receiverPhone").asText()).isEqualTo("13800138000");
        JsonNode adminReturns = okData(get("/api/admin/returns?page=1&size=20&keyword=" + orderNo),
                adminToken, null);
        assertThat(adminReturns.get("total").asLong()).isEqualTo(5);
        JsonNode adminCompleted = okData(get("/api/admin/returns?status=COMPLETED&keyword=" + orderNo),
                adminToken, null);
        assertThat(adminCompleted.get("total").asLong()).isEqualTo(3);
        JsonNode adminDetail = okData(get("/api/admin/returns/" + r3Id), adminToken, null);
        assertThat(adminDetail.get("returnNo").asText()).isEqualTo(r3.get("returnNo").asText());
        assertThat(adminDetail.get("username").asText()).isEqualTo(buyerUsername);
        assertThat(okData(get("/api/returns/" + r3Id), buyerToken, null).get("status").asText())
                .isEqualTo("COMPLETED");
        expectError(get("/api/returns/" + r3Id), otherBuyerToken, 404, 40400, "退货申请不存在");

        // 通知记录：卖家收到申请/寄回，买家收到通过/拒绝/退款完成
        JsonNode buyerNotices = okData(get("/api/notifications?page=1&size=50"), buyerToken, null);
        assertThat(buyerNotices.get("records").findValuesAsText("type"))
                .contains("RETURN_APPROVED", "RETURN_REJECTED", "RETURN_COMPLETED");
        JsonNode sellerNotices = okData(get("/api/notifications?page=1&size=50"), seller1Token, null);
        assertThat(sellerNotices.get("records").findValuesAsText("type"))
                .contains("RETURN_APPLIED", "RETURN_SHIPPED");
    }

    @Test
    void concurrentReturnsCannotExceedReturnableQuantity() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "并发退货分类-" + suffix);
        String sellerUsername = "ret_cs_" + suffix;
        okData(post("/api/admin/sellers"), adminToken,
                sellerBody(sellerUsername, "并发退货店铺-" + suffix));
        String sellerToken = loginToken(sellerUsername, "pass1234");
        long productId = createSellerPublishedProduct(sellerToken, categoryId,
                "并发退货商品-" + suffix, "10.00", 5);
        String buyerToken = loginToken(registerUser(), "pass1234");
        JsonNode order = createOrderAndAwait(buyerToken, orderBody(List.of(cartItem(productId, 3))));
        long orderId = order.get("id").asLong();
        long subOrderId = order.get("subOrders").get(0).get("id").asLong();
        long itemId = order.get("items").get(0).get("id").asLong();
        okData(post("/api/orders/" + orderId + "/pay"), buyerToken, null);
        okData(post("/api/seller/orders/" + subOrderId + "/ship"), sellerToken, null);

        String applyUrl = "/api/orders/" + orderId + "/items/" + itemId + "/returns";
        List<ApiCallResult> results = concurrentPosts(buyerToken, List.of(applyUrl, applyUrl, applyUrl, applyUrl),
                Map.of("quantity", 1, "reason", "商品质量问题"));
        assertThat(results.stream().filter(r -> r.status() == 200 && r.code() == 0).count()).isEqualTo(3);
        List<ApiCallResult> conflicts = results.stream().filter(r -> r.status() == 409).toList();
        assertThat(conflicts).hasSize(1);
        assertThat(conflicts.get(0).code()).isEqualTo(40900);
        assertThat(conflicts.get(0).message()).isEqualTo("该商品已全部申请退货，无法重复申请");
        assertThat(results.stream().filter(r -> r.status() != 200 && r.status() != 409)).isEmpty();

        JsonNode detail = okData(get("/api/orders/" + orderId), buyerToken, null);
        assertThat(detail.get("items").get(0).get("returnableQuantity").asInt()).isZero();
        assertThat(detail.get("items").get(0).get("refundedQuantity").asInt()).isZero();
        JsonNode myReturns = okData(get("/api/returns?page=1&size=10&status=PENDING_REVIEW"), buyerToken, null);
        assertThat(myReturns.get("total").asLong()).isEqualTo(3);
    }

    @Test
    void concurrentReceiveAcrossItemsRefundsExactPaidAndDeductsPoints() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "并发退款分类-" + suffix);
        String sellerUsername = "ret_cr_" + suffix;
        okData(post("/api/admin/sellers"), adminToken,
                sellerBody(sellerUsername, "并发退款店铺-" + suffix));
        String sellerToken = loginToken(sellerUsername, "pass1234");
        long productA = createSellerPublishedProduct(sellerToken, categoryId,
                "并发退款商品A-" + suffix, "10.00", 5);
        long productB = createSellerPublishedProduct(sellerToken, categoryId,
                "并发退款商品B-" + suffix, "20.00", 5);
        String buyerToken = loginToken(registerUser(), "pass1234");

        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Map<String, Object> coupon = new LinkedHashMap<>();
        coupon.put("name", "并发退款券-" + suffix);
        coupon.put("thresholdAmount", new BigDecimal("0.00"));
        coupon.put("discountAmount", new BigDecimal("5.00"));
        coupon.put("totalQuantity", 10);
        coupon.put("claimStart", now.minusHours(1).format(formatter));
        coupon.put("claimEnd", now.plusDays(2).format(formatter));
        coupon.put("validStart", now.minusHours(1).format(formatter));
        coupon.put("validEnd", now.plusDays(3).format(formatter));
        coupon.put("description", "并发退款测试券");
        coupon.put("scopeType", "ALL");
        coupon.put("stackable", true);
        coupon.put("excludeSeckill", false);
        long couponId = okData(post("/api/admin/coupons"), adminToken, coupon).get("id").asLong();
        long userCouponId = okData(post("/api/coupons/" + couponId + "/claim"), buyerToken, null)
                .get("id").asLong();
        Map<String, Object> orderRequest = orderBody(List.of(cartItem(productA, 1), cartItem(productB, 1)));
        orderRequest.put("shopCoupons", List.of(
                Map.of("shopId", shopIdOfProduct(productA), "userCouponIds", List.of(userCouponId))));
        JsonNode order = createOrderAndAwait(buyerToken, orderRequest);
        long orderId = order.get("id").asLong();
        String orderNo = order.get("orderNo").asText();
        long subOrderId = order.get("subOrders").get(0).get("id").asLong();
        long itemA = itemIdOfProduct(buyerToken, orderId, productA);
        long itemB = itemIdOfProduct(buyerToken, orderId, productB);
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("25.00");
        assertThat(order.get("discountAmount").decimalValue()).isEqualByComparingTo("5.00");

        okData(post("/api/orders/" + orderId + "/pay"), buyerToken, null);
        assertThat(pointsBalance(buyerToken)).isEqualTo(25);
        okData(post("/api/seller/orders/" + subOrderId + "/ship"), sellerToken, null);

        List<String> receiveUrls = new ArrayList<>();
        for (long productId : List.of(productA, productB)) {
            long itemId = productId == productA ? itemA : itemB;
            JsonNode applied = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"),
                    buyerToken, Map.of("quantity", 1, "reason", "商品质量问题"));
            long returnId = applied.get("id").asLong();
            okData(post("/api/seller/returns/" + returnId + "/approve"), sellerToken, null);
            okData(post("/api/returns/" + returnId + "/ship"), buyerToken,
                    Map.of("logisticsCompany", "顺丰速运", "logisticsNo", "SF-" + returnId));
            receiveUrls.add("/api/seller/returns/" + returnId + "/receive");
        }

        List<ApiCallResult> results = concurrentPosts(sellerToken, receiveUrls, null);
        assertThat(results).allSatisfy(result -> {
            assertThat(result.status()).isEqualTo(200);
            assertThat(result.code()).isZero();
        });

        JsonNode finalOrder = okData(get("/api/orders/" + orderId), buyerToken, null);
        assertThat(finalOrder.get("refundedAmount").decimalValue()).isEqualByComparingTo("25.00");
        assertThat(finalOrder.get("subOrders").get(0).get("refundedAmount").decimalValue())
                .isEqualByComparingTo("25.00");
        assertThat(finalOrder.get("items").get(0).get("refundedQuantity").asInt()).isEqualTo(1);
        assertThat(finalOrder.get("items").get(1).get("refundedQuantity").asInt()).isEqualTo(1);
        assertThat(finalOrder.get("items").get(0).get("returnableQuantity").asInt()).isZero();
        assertThat(finalOrder.get("items").get(1).get("returnableQuantity").asInt()).isZero();
        assertThat(stockOfProduct(productA)).isEqualTo(5);
        assertThat(stockOfProduct(productB)).isEqualTo(5);
        assertThat(salesOfProduct(productA)).isZero();
        assertThat(salesOfProduct(productB)).isZero();
        assertThat(pointsBalance(buyerToken)).isZero();

        JsonNode completed = okData(get("/api/seller/returns?status=COMPLETED&keyword=" + orderNo),
                sellerToken, null);
        assertThat(completed.get("total").asLong()).isEqualTo(2);
        List<BigDecimal> refunds = new ArrayList<>();
        int pointsDeducted = 0;
        for (JsonNode record : completed.get("records")) {
            refunds.add(record.get("refundAmount").decimalValue());
            pointsDeducted += record.get("pointsDeducted").asInt();
        }
        assertThat(refunds).containsExactlyInAnyOrder(new BigDecimal("8.33"), new BigDecimal("16.67"));
        assertThat(pointsDeducted).isEqualTo(25);
    }

    @Test
    void refundOnlyUnshippedOrderCompletesRefundAndCancelsFullyRefundedSubOrder() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "仅退款分类-" + suffix);
        String sellerUsername = "ret_ro_" + suffix;
        okData(post("/api/admin/sellers"), adminToken, sellerBody(sellerUsername, "仅退款店铺-" + suffix));
        String sellerToken = loginToken(sellerUsername, "pass1234");
        long productId = createSellerPublishedProduct(sellerToken, categoryId,
                "仅退款商品-" + suffix, "10.00", 10);
        String buyerToken = loginToken(registerUser(), "pass1234");
        JsonNode order = createOrderAndAwait(buyerToken, orderBody(List.of(cartItem(productId, 2))));
        long orderId = order.get("id").asLong();
        String orderNo = order.get("orderNo").asText();
        long subOrderId = order.get("subOrders").get(0).get("id").asLong();
        long itemId = order.get("items").get(0).get("id").asLong();
        okData(post("/api/orders/" + orderId + "/pay"), buyerToken, null);
        assertThat(stockOfProduct(productId)).isEqualTo(8);
        assertThat(salesOfProduct(productId)).isEqualTo(2);
        assertThat(pointsBalance(buyerToken)).isEqualTo(20);

        JsonNode shopBefore = okData(get("/api/seller/shop"), sellerToken, null);
        assertThat(shopBefore.get("returnAddress").asText()).isEmpty();
        JsonNode shopUpdated = okData(put("/api/seller/shop"), sellerToken,
                Map.of("returnAddress", "上海市浦东新区仅退款退货仓 1 号"));
        assertThat(shopUpdated.get("returnAddress").asText()).isEqualTo("上海市浦东新区仅退款退货仓 1 号");

        // 未发货订单不能用普通退货退款，已发货后才能用普通退货
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                409, 40900, "仅已发货或已完成订单的商品可申请退货",
                Map.of("quantity", 1, "reason", "商品质量问题"));
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                400, 40000, "不支持的售后类型: EXCHANGE",
                Map.of("quantity", 1, "reason", "商品质量问题", "returnType", "EXCHANGE"));

        long r1Id = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                Map.of("quantity", 1, "reason", "商品质量问题", "description", "未发货不想要了",
                        "returnType", "REFUND_ONLY")).get("id").asLong();
        JsonNode r1 = okData(get("/api/returns/" + r1Id), buyerToken, null);
        assertThat(r1.get("returnType").asText()).isEqualTo("REFUND_ONLY");
        assertThat(r1.get("returnAddress").asText()).isEmpty();
        assertThat(r1.get("refundAmount").decimalValue()).isEqualByComparingTo("10.00");
        expectError(post("/api/returns/" + r1Id + "/ship"), buyerToken,
                409, 40900, "仅退款申请无需填写退货物流",
                Map.of("logisticsCompany", "顺丰速运", "logisticsNo", "SF-RO"));

        JsonNode completed1 = okData(post("/api/seller/returns/" + r1Id + "/approve"), sellerToken, null);
        assertThat(completed1.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(completed1.get("refundAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(completed1.get("pointsDeducted").asInt()).isEqualTo(10);
        assertThat(completed1.get("completedAt").isNull()).isFalse();
        assertThat(completed1.get("reviewedAt").isNull()).isFalse();
        JsonNode afterFirst = okData(get("/api/orders/" + orderId), buyerToken, null);
        assertThat(afterFirst.get("status").asText()).isEqualTo("PAID");
        assertThat(afterFirst.get("refundedAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(afterFirst.get("subOrders").get(0).get("status").asText()).isEqualTo("PAID");
        assertThat(afterFirst.get("subOrders").get(0).get("refundedAmount").decimalValue())
                .isEqualByComparingTo("10.00");
        assertThat(afterFirst.get("items").get(0).get("refundedQuantity").asInt()).isEqualTo(1);
        assertThat(afterFirst.get("items").get(0).get("returnableQuantity").asInt()).isEqualTo(1);
        assertThat(stockOfProduct(productId)).isEqualTo(9);
        assertThat(salesOfProduct(productId)).isEqualTo(1);
        assertThat(pointsBalance(buyerToken)).isEqualTo(10);

        JsonNode sellerRow = okData(get("/api/seller/orders?keyword=" + orderNo), sellerToken, null)
                .get("records").get(0);
        assertThat(sellerRow.get("status").asText()).isEqualTo("PAID");
        assertThat(sellerRow.get("ownAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(sellerRow.get("refundedAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(sellerRow.get("netAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(sellerRow.get("items").get(0).get("refundedQuantity").asInt()).isEqualTo(1);
        assertThat(sellerRow.get("items").get(0).get("shippableQuantity").asInt()).isEqualTo(1);
        JsonNode statsAfterFirst = okData(get("/api/seller/orders/stats"), sellerToken, null);
        assertThat(statsAfterFirst.get("totalSalesAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(statsAfterFirst.get("refundAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(statsAfterFirst.get("refundRate").decimalValue()).isEqualByComparingTo("50.00");

        // 第二次仅退款退完全部数量后，子单与父订单自动关闭
        long r2Id = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                Map.of("quantity", 1, "reason", "商品质量问题", "returnType", "REFUND_ONLY")).get("id").asLong();
        JsonNode completed2 = okData(post("/api/seller/returns/" + r2Id + "/approve"), sellerToken, null);
        assertThat(completed2.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(completed2.get("refundAmount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(completed2.get("pointsDeducted").asInt()).isEqualTo(10);
        JsonNode finalOrder = okData(get("/api/orders/" + orderId), buyerToken, null);
        assertThat(finalOrder.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(finalOrder.get("cancelReason").asText()).isEqualTo("订单商品已全部退款");
        assertThat(finalOrder.get("refundedAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(finalOrder.get("subOrders").get(0).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(finalOrder.get("subOrders").get(0).get("refundedAmount").decimalValue())
                .isEqualByComparingTo("20.00");
        assertThat(finalOrder.get("items").get(0).get("refundedQuantity").asInt()).isEqualTo(2);
        assertThat(finalOrder.get("items").get(0).get("returnableQuantity").asInt()).isZero();
        assertThat(stockOfProduct(productId)).isEqualTo(10);
        assertThat(salesOfProduct(productId)).isZero();
        assertThat(pointsBalance(buyerToken)).isZero();

        JsonNode sellerFinal = okData(get("/api/seller/orders?keyword=" + orderNo), sellerToken, null)
                .get("records").get(0);
        assertThat(sellerFinal.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(sellerFinal.get("netAmount").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(sellerFinal.get("refundedAmount").decimalValue()).isEqualByComparingTo("20.00");
        JsonNode statsFinal = okData(get("/api/seller/orders/stats"), sellerToken, null);
        assertThat(statsFinal.get("totalSalesAmount").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(statsFinal.get("refundAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(statsFinal.get("refundRate").decimalValue()).isEqualByComparingTo("100.00");
        JsonNode dashboard = okData(get("/api/admin/dashboard/overview"), adminToken, null);
        assertThat(dashboard.get("refundTrend")).hasSize(7);
        assertThat(dashboard.get("totalRefundAmount").decimalValue())
                .isGreaterThanOrEqualTo(new BigDecimal("20.00"));
        assertThat(dashboard.get("todayRefundAmount").decimalValue())
                .isGreaterThanOrEqualTo(new BigDecimal("20.00"));
        assertThat(dashboard.get("completedReturns").asLong()).isGreaterThanOrEqualTo(2);
        expectError(post("/api/seller/orders/" + subOrderId + "/ship"), sellerToken,
                409, 40900, "该发货单已全额退款，无需发货");

        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                409, 40900, "仅未发货订单可申请仅退款",
                Map.of("quantity", 1, "reason", "商品质量问题", "returnType", "REFUND_ONLY"));
    }

    @Test
    void returnAddressReasonsEvidenceAndTimeoutJobs() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = createCategory(adminToken, "售后配置分类-" + suffix);
        String sellerUsername = "ret_cfg_" + suffix;
        okData(post("/api/admin/sellers"), adminToken, sellerBody(sellerUsername, "售后配置店铺-" + suffix));
        String sellerToken = loginToken(sellerUsername, "pass1234");
        long productId = createSellerPublishedProduct(sellerToken, categoryId,
                "售后配置商品-" + suffix, "20.00", 5);
        String buyerToken = loginToken(registerUser(), "pass1234");
        String returnAddress = "上海市浦东新区售后配置退货仓 8 号";
        okData(put("/api/seller/shop"), sellerToken, Map.of("returnAddress", returnAddress));

        // 退货原因配置
        String customReason = "定制原因-" + suffix;
        JsonNode createdReason = okData(post("/api/admin/return-reasons"), adminToken,
                Map.of("label", customReason, "sortOrder", 20, "enabled", true));
        long reasonId = createdReason.get("id").asLong();
        assertThat(okData(get("/api/admin/return-reasons"), adminToken, null).findValuesAsText("label"))
                .contains("商品质量问题", customReason);
        assertThat(okData(get("/api/returns/reasons"), null, null).findValuesAsText("label"))
                .contains(customReason);
        JsonNode disabledReason = okData(put("/api/admin/return-reasons/" + reasonId), adminToken,
                Map.of("label", customReason, "sortOrder", 20, "enabled", false));
        assertThat(disabledReason.get("enabled").asBoolean()).isFalse();
        assertThat(okData(get("/api/returns/reasons"), null, null).findValuesAsText("label"))
                .doesNotContain(customReason);

        // 下单并支付、发货，随后上传凭证并申请退货退款
        JsonNode order = createOrderAndAwait(buyerToken, orderBody(List.of(cartItem(productId, 1))));
        long orderId = order.get("id").asLong();
        long subOrderId = order.get("subOrders").get(0).get("id").asLong();
        long itemId = order.get("items").get(0).get("id").asLong();
        okData(post("/api/orders/" + orderId + "/pay"), buyerToken, null);
        okData(post("/api/seller/orders/" + subOrderId + "/ship"), sellerToken, null);

        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                400, 40000, "请选择有效的退货原因",
                Map.of("quantity", 1, "reason", customReason));
        expectError(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                400, 40000, "凭证图片链接无效，请重新上传",
                Map.of("quantity", 1, "reason", "商品质量问题", "evidenceImages", List.of("/bad.png")));

        MockMultipartFile image = new MockMultipartFile("file", "evidence.png", "image/png",
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47});
        String uploadContent = mockMvc.perform(multipart("/api/uploads/returns").file(image)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String evidenceUrl = objectMapper.readTree(uploadContent).get("data").get("url").asText();
        assertThat(evidenceUrl).startsWith("/api/uploads/evidence/");
        mockMvc.perform(get(evidenceUrl)).andExpect(status().isOk());

        // 公开路由权限：买家/卖家可访问原因和上传，管理员调买家退货接口返回 403
        expectError(get("/api/returns"), adminToken, 403, 40300, "无权限执行该操作");
        expectError(get("/api/seller/returns"), adminToken, 403, 40300, "无权限执行该操作");

        JsonNode applied = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                Map.of("quantity", 1, "reason", "商品质量问题", "description", "商品有瑕疵",
                        "evidenceImages", List.of(evidenceUrl)));
        long returnId = applied.get("id").asLong();
        assertThat(applied.get("returnType").asText()).isEqualTo("RETURN_REFUND");
        assertThat(applied.get("returnAddress").asText()).isEqualTo(returnAddress);
        assertThat(applied.get("evidenceImages").get(0).asText()).isEqualTo(evidenceUrl);

        // 待审核超时自动关闭
        jdbcTemplate.update("UPDATE order_returns SET created_at = ? WHERE id = ?",
                LocalDateTime.now().minusDays(8), returnId);
        int autoClosed = orderReturnService.closeExpiredPendingReviews(LocalDateTime.now().minusDays(7));
        assertThat(autoClosed).isGreaterThanOrEqualTo(1);
        JsonNode closedReturn = okData(get("/api/returns/" + returnId), buyerToken, null);
        assertThat(closedReturn.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(closedReturn.get("autoClosed").asBoolean()).isTrue();
        assertThat(orderItemReturnable(buyerToken, orderId, itemId)).isEqualTo(1);
        JsonNode buyerNotices = okData(get("/api/notifications?page=1&size=50"), buyerToken, null);
        assertThat(buyerNotices.get("records").findValuesAsText("type")).contains("RETURN_AUTO_CLOSED");

        // 买家寄回后卖家超时未确认，系统自动确认收货并完成退款
        JsonNode reapplied = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"), buyerToken,
                Map.of("quantity", 1, "reason", "商品质量问题"));
        long secondReturnId = reapplied.get("id").asLong();
        okData(post("/api/seller/returns/" + secondReturnId + "/approve"), sellerToken, null);
        okData(post("/api/returns/" + secondReturnId + "/ship"), buyerToken,
                Map.of("logisticsCompany", "顺丰速运", "logisticsNo", "SF-AUTO"));
        jdbcTemplate.update("UPDATE order_returns SET returned_at = ? WHERE id = ?",
                LocalDateTime.now().minusDays(8), secondReturnId);
        int autoCompleted = orderReturnService.autoReceiveOverdueReturns(LocalDateTime.now().minusDays(7));
        assertThat(autoCompleted).isGreaterThanOrEqualTo(1);
        JsonNode autoDone = okData(get("/api/returns/" + secondReturnId), buyerToken, null);
        assertThat(autoDone.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(autoDone.get("refundAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(orderItemReturnable(buyerToken, orderId, itemId)).isZero();
    }

    private List<ApiCallResult> concurrentPosts(String token, List<String> urls, Map<String, Object> body)
            throws Exception {
        int threadCount = urls.size();
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ApiCallResult>> futures = new ArrayList<>();
        try {
            for (String url : urls) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    var builder = post(url).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                    if (body != null) {
                        builder.contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(body));
                    }
                    var response = mockMvc.perform(builder).andReturn().getResponse();
                    JsonNode json = objectMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
                    return new ApiCallResult(response.getStatus(), json.path("code").asInt(),
                            json.path("message").asText());
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<ApiCallResult> results = new ArrayList<>();
            for (Future<ApiCallResult> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private long itemIdOfProduct(String token, long orderId, long productId) throws Exception {
        JsonNode order = okData(get("/api/orders/" + orderId), token, null);
        for (JsonNode item : order.get("items")) {
            if (item.get("productId").asLong() == productId) {
                return item.get("id").asLong();
            }
        }
        throw new AssertionError("Order item not found for product: " + productId);
    }

    private record ApiCallResult(int status, int code, String message) {
    }

    private JsonNode completeReturn(String buyerToken, String sellerToken, long orderId, long itemId,
                                    int index, String expectedRefund, int expectedReturnable,
                                    int expectedStock, int expectedPoints) throws Exception {
        JsonNode applied = okData(post("/api/orders/" + orderId + "/items/" + itemId + "/returns"),
                buyerToken, Map.of("quantity", 1, "reason", "商品质量问题"));
        long returnId = applied.get("id").asLong();
        okData(post("/api/seller/returns/" + returnId + "/approve"), sellerToken, null);
        okData(post("/api/returns/" + returnId + "/ship"), buyerToken,
                Map.of("logisticsCompany", "中通快递", "logisticsNo", "ZT-R" + index));
        JsonNode completed = okData(post("/api/seller/returns/" + returnId + "/receive"), sellerToken, null);
        assertThat(completed.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(completed.get("refundAmount").decimalValue())
                .isEqualByComparingTo(expectedRefund);
        assertThat(stockOfProduct(completed.get("productId").asLong())).isEqualTo(expectedStock);
        assertThat(pointsBalance(buyerToken)).isEqualTo(expectedPoints);
        assertThat(orderItemReturnable(buyerToken, orderId, itemId)).isEqualTo(expectedReturnable);
        return completed;
    }

    private long shopIdOfProduct(long productId) throws Exception {
        return okData(get("/api/products/" + productId), null, null).get("shopId").asLong();
    }

    private int stockOfProduct(long productId) throws Exception {
        return okData(get("/api/products/" + productId), null, null).get("skus").get(0).get("stock").asInt();
    }

    private int salesOfProduct(long productId) throws Exception {
        return okData(get("/api/products/" + productId), null, null).get("salesCount").asInt();
    }

    private int pointsBalance(String token) throws Exception {
        return okData(get("/api/points/overview"), token, null).get("balance").asInt();
    }

    private int orderItemReturnable(String token, long orderId, long itemId) throws Exception {
        JsonNode order = okData(get("/api/orders/" + orderId), token, null);
        for (JsonNode item : order.get("items")) {
            if (item.get("id").asLong() == itemId) {
                return item.get("returnableQuantity").asInt();
            }
        }
        throw new AssertionError("Order item not found: " + itemId);
    }

    private long createCategory(String adminToken, String name) throws Exception {
        String uniqueName = name + "-" + UUID.randomUUID().toString().substring(0, 8);
        return okData(post("/api/admin/categories"), adminToken,
                Map.of("name", uniqueName, "sortOrder", 1)).get("id").asLong();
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

    private Map<String, Object> cartItem(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private Map<String, Object> orderBody(List<Map<String, Object>> items) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("receiverName", "退货买家");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区退货路 8 号");
        return body;
    }
}
