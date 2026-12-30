package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import com.flashmall.ai.knowledge.AiKnowledgeEvalService;
import com.flashmall.ai.knowledge.AiKnowledgeSearchService;
import com.flashmall.ai.knowledge.AiKnowledgeSearchService.KnowledgeHit;
import com.flashmall.ai.service.AiActionExpiryScheduler;
import com.flashmall.ai.service.AiCostGuard;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import java.util.List;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("e2e")
@Testcontainers
class AiCustomerServiceIntegrationTest {

    @MockitoBean
    private OrderTimeoutPublisher orderTimeoutPublisher;

    @Container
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
    static void middleware(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    AiActionExpiryScheduler actionExpiryScheduler;

    @Autowired
    AiKnowledgeSearchService knowledgeSearchService;

    @Autowired
    AiKnowledgeEvalService knowledgeEvalService;

    @Autowired
    AiCostGuard costGuard;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Test
    void aiCustomerServiceReadAndWriteConfirmationFlowWorks() throws Exception {
        String adminToken = login("admin", "admin123");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long categoryId = data(call("POST", "/api/admin/categories", adminToken,
                Map.of("name", "AI测试分类-" + suffix, "sortOrder", 1), 200)).get("id").asLong();
        long productId = data(call("POST", "/api/admin/products", adminToken, Map.of(
                "categoryId", categoryId,
                "name", "AI测试商品-" + suffix,
                "description", "用于AI客服测试的商品",
                "imageUrl", "/demo-products/keyboard.jpg",
                "price", 66,
                "stock", 10), 200)).get("id").asLong();
        call("PATCH", "/api/admin/products/" + productId + "/status", adminToken,
                Map.of("status", "ON_SALE"), 200);

        String username = "ai_buyer_" + suffix;
        String phone = "139" + String.format("%08d", Math.abs(suffix.hashCode()) % 100_000_000);
        call("POST", "/api/auth/sms-code", null, Map.of("phone", phone), 200);
        call("POST", "/api/auth/register", null, Map.of(
                "username", username, "phone", phone, "smsCode", "111111",
                "password", "pass1234", "nickname", "AI测试买家"), 200);
        String buyerToken = login(username, "pass1234");
        JsonNode address = data(call("POST", "/api/user/addresses", buyerToken, Map.of(
                "receiverName", "AI收货人",
                "receiverPhone", "13800138000",
                "receiverAddress", "上海市浦东新区AI测试路 1 号",
                "tag", "家", "isDefault", true), 200));
        long addressId = address.get("id").asLong();

        JsonNode config = data(call("GET", "/api/ai/config", buyerToken, null, 200));
        assertThat(config.get("enabled").asBoolean()).isTrue();
        assertThat(config.get("welcome").asText()).contains("商品").contains("订单").contains("售后");
        call("GET", "/api/ai/config", adminToken, null, 403);

        // 1. Read tool + links + conversation history
        String chat1 = chat(buyerToken, null, "查询我的积分");
        assertThat(chat1).contains("event:session").contains("event:text_delta")
                .contains("/account/points").contains("event:message_end")
                .contains("\"elapsedMs\":");
        String conversationNo = extractFirst(chat1, "\"conversationNo\":\"([^\"]+)\"");
        assertThat(conversationNo).startsWith("conv");

        // 2. Write tool confirmation: approve executes exactly once
        String chatCart = chat(buyerToken, conversationNo, "把商品" + productId + "加入购物车");
        assertThat(chatCart).contains("event:action_required").contains("ADD_TO_CART")
                .contains("确认加入购物车");
        String actionNo = extractFirst(chatCart, "\"actionNo\":\"(ACT[^\"]+)\"");
        JsonNode pending = data(call("GET", "/api/ai/actions/" + actionNo, buyerToken, null, 200));
        assertThat(pending.get("status").asText()).isEqualTo("PENDING");
        JsonNode cartBefore = data(call("GET", "/api/cart", buyerToken, null, 200));
        assertThat(cartBefore.get("items")).isEmpty();

        String confirm1 = confirm(buyerToken, actionNo, true);
        assertThat(confirm1).contains("EXECUTED");
        assertThat(streamText(confirm1)).contains("已为你加入购物车");
        JsonNode cartAfter = data(call("GET", "/api/cart", buyerToken, null, 200));
        assertThat(cartAfter.get("items")).hasSize(1);
        assertThat(cartAfter.get("items").get(0).get("quantity").asInt()).isEqualTo(1);

        String confirmAgain = confirm(buyerToken, actionNo, true);
        assertThat(confirmAgain).contains("EXECUTED");
        JsonNode cartAfterAgain = data(call("GET", "/api/cart", buyerToken, null, 200));
        assertThat(cartAfterAgain.get("items").get(0).get("quantity").asInt()).isEqualTo(1);

        // 3. Reject flow does not execute
        String chatDeny = chat(buyerToken, conversationNo, "把商品" + productId + "加入购物车");
        String denyActionNo = extractFirst(chatDeny, "\"actionNo\":\"(ACT[^\"]+)\"");
        String denied = confirm(buyerToken, denyActionNo, false);
        assertThat(denied).contains("REJECTED");
        assertThat(streamText(denied)).contains("已取消");
        JsonNode cartStill = data(call("GET", "/api/cart", buyerToken, null, 200));
        assertThat(cartStill.get("items").get(0).get("quantity").asInt()).isEqualTo(1);

        // 4. AI order: single shop, pending payment, no auto payment
        String chatOrder = chat(buyerToken, conversationNo,
                "用地址" + addressId + "下单商品" + productId);
        assertThat(chatOrder).contains("event:action_required").contains("CREATE_ORDER")
                .contains("确认提交订单").contains("实付金额").contains("待支付");
        String orderActionNo = extractFirst(chatOrder, "\"actionNo\":\"(ACT[^\"]+)\"");
        String orderConfirmed = confirm(buyerToken, orderActionNo, true);
        assertThat(orderConfirmed).contains("EXECUTED");
        assertThat(streamText(orderConfirmed)).contains("订单已创建");
        JsonNode latestOrder = waitForLatestOrder(buyerToken);
        assertThat(latestOrder.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(latestOrder.get("totalAmount").decimalValue()).isEqualByComparingTo("66.00");

        // 5. Model failure returns only generic fallback
        String fallback = chat(buyerToken, conversationNo, "触发错误");
        assertThat(fallback).contains("event:fallback")
                .contains("AI 客服暂时无法处理，请稍后再试")
                .doesNotContain("500").doesNotContain("mock model unavailable");

        // 6. Rename, list, messages, ownership
        call("PUT", "/api/ai/conversations/" + conversationNo, buyerToken,
                Map.of("title", "我的AI咨询"), 200);
        JsonNode conversations = data(call("GET", "/api/ai/conversations?page=1&size=20", buyerToken, null, 200));
        assertThat(conversations.get("total").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(conversations.get("records").get(0).get("title").asText()).isEqualTo("我的AI咨询");
        JsonNode messages = data(call("GET", "/api/ai/conversations/" + conversationNo
                + "/messages?page=1&size=100", buyerToken, null, 200));
        assertThat(messages.get("total").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(messages.toString()).contains("查询我的积分").contains("ACTION_CARD");

        // 7. Delete hard-deletes all conversation data and Agent state
        Long conversationId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_conversations WHERE conversation_no = ?", Long.class, conversationNo);
        assertThat(count("ai_messages", conversationId)).isGreaterThan(0);
        assertThat(count("ai_pending_actions", conversationId)).isGreaterThan(0);
        assertThat(count("ai_tool_calls", conversationId)).isGreaterThan(0);
        assertThat(count("ai_model_calls", conversationId)).isGreaterThan(0);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM agentscope_sessions WHERE session_id LIKE ?",
                Long.class, "%:" + conversationNo)).isGreaterThan(0);
        call("DELETE", "/api/ai/conversations/" + conversationNo, buyerToken, null, 200);
        assertThat(count("ai_messages", conversationId)).isZero();
        assertThat(count("ai_pending_actions", conversationId)).isZero();
        assertThat(count("ai_tool_calls", conversationId)).isZero();
        assertThat(count("ai_model_calls", conversationId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_conversations WHERE id = ?", Long.class, conversationId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM agentscope_sessions WHERE session_id LIKE ?",
                Long.class, "%:" + conversationNo)).isZero();
        call("GET", "/api/ai/conversations/" + conversationNo + "/messages", buyerToken, null, 404);

        // 8. Permission boundaries
        String otherUsername = "ai_other_" + suffix;
        String otherPhone = "138" + String.format("%08d", Math.abs(suffix.hashCode()) % 100_000_000);
        call("POST", "/api/auth/sms-code", null, Map.of("phone", otherPhone), 200);
        call("POST", "/api/auth/register", null, Map.of(
                "username", otherUsername, "phone", otherPhone, "smsCode", "111111",
                "password", "pass1234"), 200);
        String otherToken = login(otherUsername, "pass1234");
        call("GET", "/api/ai/actions/" + actionNo, otherToken, null, 404);
        call("POST", "/api/ai/chat", null, Map.of("message", "你好"), 401);
        // SSE endpoint validation errors still return JSON instead of conflicting with text/event-stream
        HttpResponse<String> badRequest = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/ai/chat"))
                .header("Authorization", "Bearer " + buyerToken)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString("{\"message\":\"   \"}"))
                .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(badRequest.statusCode()).isEqualTo(400);
        assertThat(badRequest.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/json");
        assertThat(badRequest.body()).contains("请输入消息内容");
    }

    @Test
    void aiWriteToolsBatchExpiryAndFailureAreSafe() throws Exception {
        String adminToken = login("admin", "admin123");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long categoryId = data(call("POST", "/api/admin/categories", adminToken,
                Map.of("name", "AI写操作分类-" + suffix, "sortOrder", 1), 200)).get("id").asLong();
        long productId = data(call("POST", "/api/admin/products", adminToken, Map.of(
                "categoryId", categoryId,
                "name", "AI写操作商品-" + suffix,
                "description", "用于AI写操作测试的商品",
                "imageUrl", "/demo-products/keyboard.jpg",
                "price", 88,
                "stock", 10), 200)).get("id").asLong();
        call("PATCH", "/api/admin/products/" + productId + "/status", adminToken,
                Map.of("status", "ON_SALE"), 200);
        JsonNode productDetail = data(call("GET", "/api/admin/products/" + productId, adminToken, null, 200));
        long skuId = productDetail.get("skus").get(0).get("id").asLong();

        // Buyer A: batch confirm execute/cancel, favorite toggle
        String buyerA = registerBuyer("ai_batch_" + suffix);
        String batchReject = chat(buyerA, null, "批量操作商品" + productId);
        assertThat(batchReject).contains("event:action_required").contains("确认以下操作")
                .contains("本次将执行 2 项写操作");
        String rejectedActionNo = extractFirst(batchReject, "\"actionNo\":\"(ACT[^\"]+)\"");
        String rejectedBatch = confirm(buyerA, rejectedActionNo, false);
        assertThat(rejectedBatch).contains("REJECTED");
        assertThat(data(call("GET", "/api/favorites?page=1&size=10", buyerA, null, 200))
                .get("total").asLong()).isZero();
        assertThat(pointsCheckedToday(buyerA)).isFalse();

        String batchApprove = chat(buyerA, null, "批量操作商品" + productId);
        String approvedActionNo = extractFirst(batchApprove, "\"actionNo\":\"(ACT[^\"]+)\"");
        String approvedBatch = confirm(buyerA, approvedActionNo, true);
        assertThat(approvedBatch).contains("EXECUTED");
        assertThat(data(call("GET", "/api/favorites?page=1&size=10", buyerA, null, 200))
                .get("total").asLong()).isEqualTo(1);
        assertThat(pointsCheckedToday(buyerA)).isTrue();
        String batchAgain = confirm(buyerA, approvedActionNo, true);
        assertThat(batchAgain).contains("EXECUTED");
        assertThat(data(call("GET", "/api/favorites?page=1&size=10", buyerA, null, 200))
                .get("total").asLong()).isEqualTo(1);

        String cancelFavorite = chat(buyerA, null, "取消收藏商品" + productId);
        String cancelFavoriteActionNo = extractFirst(cancelFavorite, "\"actionNo\":\"(ACT[^\"]+)\"");
        assertThat(confirm(buyerA, cancelFavoriteActionNo, true)).contains("EXECUTED");
        assertThat(data(call("GET", "/api/favorites?page=1&size=10", buyerA, null, 200))
                .get("total").asLong()).isZero();

        // Buyer B: coupon claim, cart update and remove
        long couponId = createCoupon(adminToken, suffix);
        String buyerB = registerBuyer("ai_cart_" + suffix);
        String claimChat = chat(buyerB, null, "领取优惠券" + couponId);
        assertThat(claimChat).contains("event:action_required").contains("CLAIM_COUPON");
        String claimActionNo = extractFirst(claimChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        assertThat(data(call("GET", "/api/coupons/mine", buyerB, null, 200))).isEmpty();
        assertThat(confirm(buyerB, claimActionNo, true)).contains("EXECUTED");
        assertThat(data(call("GET", "/api/coupons/mine", buyerB, null, 200)).size()).isEqualTo(1);

        call("POST", "/api/cart/items", buyerB,
                Map.of("productId", productId, "skuId", skuId, "quantity", 1), 200);
        String updateChat = chat(buyerB, null, "修改购物车规格" + skuId + "数量 3");
        assertThat(updateChat).contains("event:action_required").contains("UPDATE_CART_ITEM");
        String updateActionNo = extractFirst(updateChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        assertThat(confirm(buyerB, updateActionNo, true)).contains("EXECUTED");
        JsonNode cartUpdated = data(call("GET", "/api/cart", buyerB, null, 200));
        assertThat(cartUpdated.get("items").get(0).get("quantity").asInt()).isEqualTo(3);

        String removeChat = chat(buyerB, null, "移除购物车规格" + skuId);
        assertThat(removeChat).contains("event:action_required").contains("REMOVE_CART_ITEM");
        String removeActionNo = extractFirst(removeChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        assertThat(confirm(buyerB, removeActionNo, true)).contains("EXECUTED");
        assertThat(data(call("GET", "/api/cart", buyerB, null, 200)).get("items")).isEmpty();

        // Buyer C: expiry blocks execution (manual confirm + scheduled scan)
        String buyerC = registerBuyer("ai_expire_" + suffix);
        String expireChat = chat(buyerC, null, "把商品" + productId + "加入购物车");
        String expireActionNo = extractFirst(expireChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        jdbcTemplate.update("UPDATE ai_pending_actions SET expires_at = ? WHERE action_no = ?",
                LocalDateTime.now().minusMinutes(1), expireActionNo);
        String expiredConfirm = confirm(buyerC, expireActionNo, true);
        assertThat(expiredConfirm).contains("\"status\":\"EXPIRED\"").contains("action_expired");
        assertThat(data(call("GET", "/api/cart", buyerC, null, 200)).get("items")).isEmpty();

        String scanChat = chat(buyerC, null, "把商品" + productId + "加入购物车");
        String scanActionNo = extractFirst(scanChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        jdbcTemplate.update("UPDATE ai_pending_actions SET expires_at = ? WHERE action_no = ?",
                LocalDateTime.now().minusMinutes(1), scanActionNo);
        actionExpiryScheduler.expirePendingActions();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ai_pending_actions WHERE action_no = ?", String.class, scanActionNo))
                .isEqualTo("EXPIRED");
        String scanConfirm = confirm(buyerC, scanActionNo, true);
        assertThat(scanConfirm).contains("\"status\":\"EXPIRED\"").contains("action_expired");
        assertThat(data(call("GET", "/api/cart", buyerC, null, 200)).get("items")).isEmpty();

        // Buyer D: AI order automatically applies the best available coupon
        String buyerD = registerBuyer("ai_order_" + suffix);
        call("POST", "/api/coupons/" + couponId + "/claim", buyerD, null, 200);
        long addressId = data(call("POST", "/api/user/addresses", buyerD, Map.of(
                "receiverName", "AI优惠券买家",
                "receiverPhone", "13800138001",
                "receiverAddress", "上海市浦东新区AI优惠测试路 2 号",
                "tag", "家", "isDefault", true), 200)).get("id").asLong();
        String couponOrderChat = chat(buyerD, null, "用地址" + addressId + "下单商品" + productId);
        assertThat(couponOrderChat).contains("event:action_required").contains("CREATE_ORDER")
                .contains("AI测试券-" + suffix).contains("78.00").contains("待支付");
        String couponOrderActionNo = extractFirst(couponOrderChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        assertThat(confirm(buyerD, couponOrderActionNo, true)).contains("EXECUTED");
        JsonNode couponOrder = waitForLatestOrder(buyerD);
        assertThat(couponOrder.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(couponOrder.get("totalAmount").decimalValue()).isEqualByComparingTo("78.00");
        assertThat(couponOrder.get("coupons").toString()).contains("AI测试券-" + suffix);

        // Buyer C: confirmed action fails after stock/status change and rolls back
        String failChat = chat(buyerC, null, "把商品" + productId + "加入购物车");
        String failActionNo = extractFirst(failChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        call("PATCH", "/api/admin/products/" + productId + "/status", adminToken,
                Map.of("status", "OFF_SHELF"), 200);
        String failedConfirm = confirm(buyerC, failActionNo, true);
        assertThat(failedConfirm).contains("\"status\":\"FAILED\"")
                .doesNotContain("Exception").doesNotContain("PROVIDER_ERROR");
        JsonNode failedView = data(call("GET", "/api/ai/actions/" + failActionNo, buyerC, null, 200));
        assertThat(failedView.get("status").asText()).isEqualTo("FAILED");
        assertThat(failedView.path("result").path("message").asText()).isNotBlank();
        assertThat(data(call("GET", "/api/cart", buyerC, null, 200)).get("items")).isEmpty();
    }

    @Test
    void knowledgeBaseSearchAndMockAgentToolWork() throws Exception {
        List<KnowledgeHit> faqHits = knowledgeSearchService.search("积分怎么获得", "PLATFORM_FAQ", null, null);
        assertThat(faqHits).isNotEmpty();
        assertThat(faqHits.get(0).docType()).isEqualTo("PLATFORM_FAQ");
        assertThat(faqHits.get(0).title()).contains("积分");

        List<KnowledgeHit> templates = knowledgeSearchService.search(
                "七天无理由退货规则", "AFTER_SALES_RULE", null, null);
        assertThat(templates).isNotEmpty();
        assertThat(templates.get(0).title()).isEqualTo("通用七天无理由退货规则模板");

        Long freshRuleId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_knowledge_docs WHERE title = ?", Long.class,
                "生鲜与定制商品售后规则模板");
        long selectionShopId = 777_777L;
        jdbcTemplate.update("DELETE FROM ai_shop_rule_selections WHERE shop_id = ?", selectionShopId);
        jdbcTemplate.update("INSERT INTO ai_shop_rule_selections (shop_id, rule_doc_id) VALUES (?, ?)",
                selectionShopId, freshRuleId);
        List<KnowledgeHit> selectedRule = knowledgeSearchService.search(
                "生鲜商品破损怎么售后", "AFTER_SALES_RULE", null, selectionShopId);
        assertThat(selectedRule).hasSize(1);
        assertThat(selectedRule.get(0).docId()).isEqualTo(freshRuleId);
        assertThat(selectedRule.get(0).snippet()).contains("24 小时");
        assertThat(knowledgeSearchService.search("🦄🦄", null, null, null)).isEmpty();

        String adminToken = login("admin", "admin123");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long categoryId = data(call("POST", "/api/admin/categories", adminToken,
                Map.of("name", "AI知识库分类-" + suffix, "sortOrder", 1), 200)).get("id").asLong();
        long productId = data(call("POST", "/api/admin/products", adminToken, Map.of(
                "categoryId", categoryId,
                "name", "AI知识库商品-" + suffix,
                "description", "用于知识库测试的商品",
                "imageUrl", "/demo-products/keyboard.jpg",
                "price", 99,
                "stock", 10), 200)).get("id").asLong();
        call("PATCH", "/api/admin/products/" + productId + "/status", adminToken,
                Map.of("status", "ON_SALE"), 200);
        jdbcTemplate.update("INSERT INTO ai_knowledge_docs "
                        + "(doc_type, owner_type, product_id, title, content, source_url, version) "
                        + "VALUES ('PRODUCT_DESCRIPTION', 'SELLER', ?, ?, ?, ?, 1)",
                productId, "AI知识库商品说明",
                "这款AI知识库测试蓝牙键盘支持蓝牙5.3三模连接，续航约120小时，包装内含键盘和数据线。",
                "/products/" + productId);

        List<KnowledgeHit> productHits = knowledgeSearchService.search(
                "蓝牙键盘续航多久", "PRODUCT_DESCRIPTION", productId, null);
        assertThat(productHits).isNotEmpty();
        assertThat(productHits.get(0).title()).isEqualTo("AI知识库商品说明");
        assertThat(productHits.get(0).snippet()).contains("续航约120小时");
        assertThat(productHits.get(0).sourceUrl()).isEqualTo("/products/" + productId);

        Long docId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_knowledge_docs WHERE title = ? AND product_id = ?",
                Long.class, "AI知识库商品说明", productId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_knowledge_chunks WHERE doc_id = ?", Long.class, docId)).isEqualTo(1);

        jdbcTemplate.update("UPDATE ai_knowledge_docs SET title = ?, content = ?, version = version + 1 "
                        + "WHERE id = ?",
                "AI知识库商品说明（更新）",
                "这款纯棉T恤采用精梳棉面料，尺码偏大，建议选择小一码，支持机洗。", docId);
        List<KnowledgeHit> updatedHits = knowledgeSearchService.search(
                "纯棉T恤尺码怎么选", "PRODUCT_DESCRIPTION", productId, null);
        assertThat(updatedHits).isNotEmpty();
        assertThat(updatedHits.get(0).title()).contains("更新");
        assertThat(updatedHits.get(0).snippet()).contains("纯棉T恤");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_knowledge_chunks WHERE doc_id = ?", Long.class, docId)).isEqualTo(1);

        call("PATCH", "/api/admin/products/" + productId + "/status", adminToken,
                Map.of("status", "OFF_SHELF"), 200);
        assertThat(knowledgeSearchService.search(
                "纯棉T恤尺码怎么选", "PRODUCT_DESCRIPTION", productId, null)).isEmpty();

        String buyer = registerBuyer("ai_kb_" + suffix);
        String chatResponse = chat(buyer, null, "七天无理由退货规则是什么");
        assertThat(chatResponse).contains("tool_status").contains("search_knowledge_base")
                .contains("/orders?section=returns").contains("message_end");
        assertThat(streamText(chatResponse)).contains("知识库");
        Long toolCallCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_tool_calls WHERE tool_name = 'search_knowledge_base' "
                        + "AND status = 'SUCCESS'", Long.class);
        assertThat(toolCallCount).isGreaterThanOrEqualTo(1);
    }

    @Test
    void knowledgeHybridRetrievalLogsAndEvalSetWork() {
        AiKnowledgeEvalService.EvalReport report = knowledgeEvalService.runEval();
        assertThat(report.total()).isGreaterThanOrEqualTo(30);
        assertThat(report.passRate()).isGreaterThanOrEqualTo(0.75);
        assertThat(report.cases()).anySatisfy(item -> assertThat(item.hitTitles()).isNotEmpty());

        Long logCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_knowledge_retrieval_logs", Long.class);
        assertThat(logCount).isGreaterThanOrEqualTo((long) report.total());
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT rewritten_query, hits_json FROM ai_knowledge_retrieval_logs "
                        + "WHERE query_text = ? ORDER BY id DESC LIMIT 1", "积分怎么获得");
        assertThat(String.valueOf(row.get("rewritten_query"))).contains("积分");
        assertThat(String.valueOf(row.get("hits_json")))
                .contains("vectorScore").contains("keywordScore");
    }

    @Test
    void aiAdminStatsAndDailyTokenBudgetWork() throws Exception {
        String adminToken = login("admin", "admin123");
        JsonNode stats = data(call("GET", "/api/admin/ai/stats?days=7", adminToken, null, 200));
        assertThat(stats.get("today").get("modelCalls").asLong()).isGreaterThanOrEqualTo(0);
        assertThat(stats.get("today").has("totalTokens")).isTrue();
        assertThat(stats.get("today").has("toolCalls")).isTrue();
        assertThat(stats.get("daily").size()).isEqualTo(7);
        assertThat(stats.get("topTools").isArray()).isTrue();
        String sellerToken = login("seller", "seller123");
        call("GET", "/api/admin/ai/stats", sellerToken, null, 403);
        call("GET", "/api/admin/ai/stats", null, null, 401);

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String username = "ai_cost_" + suffix;
        String buyerToken = registerBuyer(username);
        Long buyerId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?", Long.class, username);
        assertThat(buyerId).isNotNull();
        costGuard.recordTokens(buyerId, (int) costGuard.dailyTokenLimit());
        assertThat(costGuard.usedTokens(buyerId)).isGreaterThanOrEqualTo(costGuard.dailyTokenLimit());
        HttpResponse<String> limited = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/ai/chat"))
                .header("Authorization", "Bearer " + buyerToken)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString("{\"message\":\"你好\"}"))
                .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.headers().firstValue("Content-Type").orElse(""))
                .startsWith("application/json");
        assertThat(limited.body()).contains("今日 AI 服务额度已用完");
    }

    @Test
    void knowledgeAdminManagementSellerRuleAndEvalWork() throws Exception {
        String adminToken = login("admin", "admin123");
        JsonNode page = data(call("GET", "/api/admin/ai/knowledge/docs?page=1&size=50",
                adminToken, null, 200));
        assertThat(page.get("total").asLong()).isGreaterThanOrEqualTo(4);

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        JsonNode created = data(call("POST", "/api/admin/ai/knowledge/docs", adminToken, Map.of(
                "docType", "PLATFORM_FAQ",
                "title", "AI管理测试FAQ-" + suffix,
                "content", "问：测试优惠码怎么使用？\n答：在结算页输入测试优惠码即可抵扣。"), 200));
        long docId = created.get("id").asLong();
        assertThat(created.get("status").asText()).isEqualTo("ENABLED");
        assertThat(created.get("indexedVersion").asInt()).isEqualTo(1);
        assertThat(knowledgeSearchService.search("测试优惠码怎么使用", "PLATFORM_FAQ", null, null))
                .extracting(KnowledgeHit::docId).contains(docId);

        JsonNode updated = data(call("PUT", "/api/admin/ai/knowledge/docs/" + docId, adminToken, Map.of(
                "docType", "PLATFORM_FAQ",
                "title", "AI管理测试FAQ更新-" + suffix,
                "content", "问：测试积分兑换怎么使用？\n答：打开我的积分页面即可兑换。"), 200));
        assertThat(updated.get("version").asInt()).isEqualTo(2);
        assertThat(updated.get("title").asText()).contains("更新");

        call("PATCH", "/api/admin/ai/knowledge/docs/" + docId + "/status", adminToken,
                Map.of("status", "DISABLED"), 200);
        assertThat(knowledgeSearchService.search("测试积分兑换怎么使用", "PLATFORM_FAQ", null, null))
                .extracting(KnowledgeHit::docId).doesNotContain(docId);
        call("PATCH", "/api/admin/ai/knowledge/docs/" + docId + "/status", adminToken,
                Map.of("status", "ENABLED"), 200);

        JsonNode reindex = data(call("POST", "/api/admin/ai/knowledge/reindex", adminToken, Map.of(), 200));
        assertThat(reindex.get("indexed").asInt()).isGreaterThanOrEqualTo(1);
        JsonNode logs = data(call("GET", "/api/admin/ai/knowledge/logs?limit=5", adminToken, null, 200));
        assertThat(logs.isArray()).isTrue();
        assertThat(logs.size()).isGreaterThan(0);
        JsonNode eval = data(call("GET", "/api/admin/ai/knowledge/eval", adminToken, null, 200));
        assertThat(eval.get("total").asInt()).isGreaterThanOrEqualTo(30);
        assertThat(eval.get("passRate").asDouble()).isGreaterThanOrEqualTo(0.75);

        String sellerToken = login("seller", "seller123");
        JsonNode syncFirst = data(call("POST", "/api/admin/ai/knowledge/products/sync", adminToken,
                Map.of(), 200));
        assertThat(syncFirst.get("totalOnSale").asInt()).isGreaterThanOrEqualTo(1);
        JsonNode syncSecond = data(call("POST", "/api/admin/ai/knowledge/products/sync", adminToken,
                Map.of(), 200));
        assertThat(syncSecond.get("created").asInt()).isZero();
        assertThat(syncSecond.get("updated").asInt()).isZero();
        assertThat(syncSecond.get("indexed").asInt()).isZero();
        call("POST", "/api/admin/ai/knowledge/products/sync", sellerToken, Map.of(), 403);

        JsonNode rule = data(call("GET", "/api/seller/ai/knowledge/rule", sellerToken, null, 200));
        assertThat(rule.get("templates").size()).isGreaterThanOrEqualTo(2);
        assertThat(rule.get("templates").get(0).get("content").asText()).isNotBlank();
        long ruleDocId = rule.get("templates").get(0).get("id").asLong();
        JsonNode selected = data(call("PUT", "/api/seller/ai/knowledge/rule", sellerToken,
                Map.of("ruleDocId", ruleDocId), 200));
        assertThat(selected.get("selectedRuleDocId").asLong()).isEqualTo(ruleDocId);
        JsonNode cleared = data(call("PUT", "/api/seller/ai/knowledge/rule", sellerToken,
                Map.of(), 200));
        assertThat(cleared.hasNonNull("selectedRuleDocId")).isFalse();
        call("GET", "/api/seller/ai/knowledge/rule", adminToken, null, 403);
        call("GET", "/api/admin/ai/knowledge/docs", sellerToken, null, 403);

        call("DELETE", "/api/admin/ai/knowledge/docs/" + docId, adminToken, null, 200);
        call("GET", "/api/admin/ai/knowledge/docs/" + docId, adminToken, null, 404);
    }

    @Test
    void aiRecommendProfileCancelAndConfirmReceiptWork() throws Exception {
        String adminToken = login("admin", "admin123");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String categoryName = "AI偏好分类-" + suffix;
        long categoryId = data(call("POST", "/api/admin/categories", adminToken,
                Map.of("name", categoryName, "sortOrder", 1), 200)).get("id").asLong();
        long productId = data(call("POST", "/api/admin/products", adminToken, Map.of(
                "categoryId", categoryId,
                "name", "华为AI测试手机-" + suffix,
                "description", "用于AI偏好推荐与新写工具测试",
                "imageUrl", "/demo-products/keyboard.jpg",
                "price", 99,
                "stock", 10), 200)).get("id").asLong();
        call("PATCH", "/api/admin/products/" + productId + "/status", adminToken,
                Map.of("status", "ON_SALE"), 200);
        String buyer = registerBuyer("ai_tools_" + suffix);
        call("PUT", "/api/ai/profile", buyer, Map.of(
                "preferredCategories", List.of(categoryName),
                "preferredBrands", List.of("华为"),
                "budgetMin", 50, "budgetMax", 200,
                "communicationStyle", "CONCISE"), 200);
        long addressId = data(call("POST", "/api/user/addresses", buyer, Map.of(
                "receiverName", "工具测试收货人", "receiverPhone", "13800138000",
                "receiverAddress", "上海市浦东新区工具测试路 1 号", "tag", "家", "isDefault", true), 200))
                .get("id").asLong();

        String recommend = chat(buyer, null, "按偏好推荐商品");
        assertThat(recommend).contains("正在为您挑选商品")
                .contains("/products/" + productId)
                .contains("event:message_end");
        assertThat(streamText(recommend)).contains("已按您的喜好为您推荐商品");
        Long recommendToolCalls = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_tool_calls WHERE tool_name = 'recommend_products' "
                        + "AND status = 'SUCCESS'", Long.class);
        assertThat(recommendToolCalls).isGreaterThanOrEqualTo(1);

        String orderChat = chat(buyer, null, "用地址" + addressId + "下单商品" + productId);
        String orderActionNo = extractFirst(orderChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        confirm(buyer, orderActionNo, true);
        JsonNode latestOrder = waitForLatestOrder(buyer);
        long orderId = latestOrder.get("id").asLong();
        assertThat(latestOrder.get("status").asText()).isEqualTo("PENDING_PAYMENT");

        String cancelChat = chat(buyer, null, "取消订单" + orderId);
        assertThat(cancelChat).contains("event:action_required").contains("CANCEL_ORDER")
                .contains("确认取消订单");
        String cancelActionNo = extractFirst(cancelChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        JsonNode cancelAction = data(call("GET", "/api/ai/actions/" + cancelActionNo, buyer, null, 200));
        assertThat(cancelAction.get("status").asText()).isEqualTo("PENDING");
        String cancelConfirmed = confirm(buyer, cancelActionNo, true);
        assertThat(cancelConfirmed).contains("EXECUTED");
        assertThat(streamText(cancelConfirmed)).contains("已取消");
        JsonNode cancelledOrder = data(call("GET", "/api/orders/" + orderId, buyer, null, 200));
        assertThat(cancelledOrder.get("status").asText()).isEqualTo("CANCELLED");

        String secondOrderChat = chat(buyer, null, "用地址" + addressId + "下单商品" + productId);
        String secondActionNo = extractFirst(secondOrderChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        confirm(buyer, secondActionNo, true);
        JsonNode secondOrder = waitForLatestOrder(buyer);
        long secondOrderId = secondOrder.get("id").asLong();
        long subOrderId = data(call("GET", "/api/orders/" + secondOrderId, buyer, null, 200))
                .get("subOrders").get(0).get("id").asLong();
        jdbcTemplate.update("UPDATE order_sub_orders SET status = 'SHIPPED', shipped_at = NOW() WHERE id = ?",
                subOrderId);
        jdbcTemplate.update("UPDATE orders SET status = 'SHIPPED', shipped_at = NOW() WHERE id = ?",
                secondOrderId);

        String receiptChat = chat(buyer, null, "确认收货 订单" + secondOrderId + " 发货单" + subOrderId);
        assertThat(receiptChat).contains("event:action_required").contains("CONFIRM_RECEIPT")
                .contains("确认收货");
        String receiptActionNo = extractFirst(receiptChat, "\"actionNo\":\"(ACT[^\"]+)\"");
        String receiptConfirmed = confirm(buyer, receiptActionNo, true);
        assertThat(receiptConfirmed).contains("EXECUTED");
        assertThat(streamText(receiptConfirmed)).contains("已确认收货");
        JsonNode receivedOrder = data(call("GET", "/api/orders/" + secondOrderId, buyer, null, 200));
        assertThat(receivedOrder.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(receivedOrder.get("subOrders").get(0).get("status").asText()).isEqualTo("COMPLETED");
    }

    @Test
    void userProfileCrudAndMockAgentToolWork() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String buyer = registerBuyer("ai_profile_" + suffix);
        JsonNode empty = data(call("GET", "/api/ai/profile", buyer, null, 200));
        assertThat(empty.get("configured").asBoolean()).isFalse();
        assertThat(empty.get("preferredCategories")).isEmpty();
        assertThat(empty.get("communicationStyle").asText()).isEqualTo("BALANCED");
        assertThat(isNullField(empty, "preferredAddress")).isTrue();

        JsonNode address = data(call("POST", "/api/user/addresses", buyer, Map.of(
                "receiverName", "画像收货人",
                "receiverPhone", "13800138123",
                "receiverAddress", "上海市浦东新区画像路 88 号",
                "tag", "公司", "isDefault", true), 200));
        long addressId = address.get("id").asLong();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("preferredCategories", List.of("数码", "食品"));
        body.put("budgetMin", new BigDecimal("50.00"));
        body.put("budgetMax", new BigDecimal("300.50"));
        body.put("preferredBrands", List.of("华为", "小米"));
        body.put("preferredSpecs", "深色 大容量");
        body.put("communicationStyle", "CONCISE");
        body.put("afterSalesPreference", "优先上门取件");
        body.put("preferredAddressId", addressId);

        JsonNode updated = data(call("PUT", "/api/ai/profile", buyer, body, 200));
        assertThat(updated.get("configured").asBoolean()).isTrue();
        assertThat(updated.get("preferredCategories").toString()).contains("数码").contains("食品");
        assertThat(updated.get("budgetMin").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(updated.get("budgetMax").decimalValue()).isEqualByComparingTo("300.50");
        assertThat(updated.get("preferredBrands").toString()).contains("华为").contains("小米");
        assertThat(updated.get("preferredSpecs").asText()).isEqualTo("深色 大容量");
        assertThat(updated.get("communicationStyle").asText()).isEqualTo("CONCISE");
        assertThat(updated.get("afterSalesPreference").asText()).isEqualTo("优先上门取件");
        assertThat(updated.get("preferredAddress").get("tag").asText()).isEqualTo("公司");
        assertThat(updated.get("preferredAddress").get("phoneMasked").asText()).isEqualTo("138****8123");
        assertThat(updated.get("preferredAddress").get("addressMasked").asText())
                .contains("****").doesNotContain("13800138123").doesNotContain("画像路 88 号");

        Map<String, Object> badBudget = new LinkedHashMap<>(body);
        badBudget.put("budgetMin", new BigDecimal("400"));
        call("PUT", "/api/ai/profile", buyer, badBudget, 400);
        Map<String, Object> badStyle = new LinkedHashMap<>(body);
        badStyle.put("communicationStyle", "CHATTY");
        call("PUT", "/api/ai/profile", buyer, badStyle, 400);
        Map<String, Object> badAddress = new LinkedHashMap<>(body);
        badAddress.put("preferredAddressId", 999_999_999L);
        call("PUT", "/api/ai/profile", buyer, badAddress, 404);

        String adminToken = login("admin", "admin123");
        call("GET", "/api/ai/profile", adminToken, null, 403);

        String chatResponse = chat(buyer, null, "根据我的偏好推荐商品");
        assertThat(chatResponse).contains("tool_status").contains("get_user_profile")
                .contains("message_end");
        assertThat(streamText(chatResponse)).contains("您的喜好");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_tool_calls WHERE tool_name = 'get_user_profile' "
                        + "AND status = 'SUCCESS'", Long.class)).isGreaterThanOrEqualTo(1);

        call("DELETE", "/api/ai/profile", buyer, null, 200);
        JsonNode cleared = data(call("GET", "/api/ai/profile", buyer, null, 200));
        assertThat(cleared.get("configured").asBoolean()).isFalse();
        assertThat(cleared.get("preferredCategories")).isEmpty();
        assertThat(isNullField(cleared, "preferredAddress")).isTrue();
    }

    @Test
    void aiRateLimitAndInputLimitAreEnforced() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String buyer = registerBuyer("ai_limit_" + suffix);
        JsonNode tooLong = call("POST", "/api/ai/chat", buyer,
                Map.of("message", "a".repeat(1001)), 400);
        assertThat(tooLong.get("message").asText()).contains("1000");

        for (int i = 0; i < 10; i++) {
            assertThat(chat(buyer, null, "你好")).contains("event:message_end");
        }
        JsonNode limited = call("POST", "/api/ai/chat", buyer, Map.of("message", "你好"), 429);
        assertThat(limited.get("message").asText()).contains("频繁");
    }

    @Test
    void aiFeedbackAndHumanHandoffFlowWorks() throws Exception {
        String adminToken = login("admin", "admin123");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long categoryId = data(call("POST", "/api/admin/categories", adminToken,
                Map.of("name", "AI转人工分类-" + suffix, "sortOrder", 1), 200)).get("id").asLong();
        long productId = data(call("POST", "/api/admin/products", adminToken, Map.of(
                "categoryId", categoryId,
                "name", "AI转人工测试商品-" + suffix,
                "description", "用于测试 AI 转人工",
                "imageUrl", "/demo-products/keyboard.jpg",
                "price", 99,
                "stock", 10), 200)).get("id").asLong();
        call("PATCH", "/api/admin/products/" + productId + "/status", adminToken,
                Map.of("status", "ON_SALE"), 200);

        String buyerToken = registerBuyer("ai_handoff_" + suffix);
        String sse = chatWithContext(buyerToken, "我要转人工", productId);
        assertThat(streamText(sse)).contains("联系卖家");
        JsonNode session = streamEvent(sse, "session");
        JsonNode end = streamEvent(sse, "message_end");
        long messageId = end.get("messageId").asLong();
        assertThat(messageId).isPositive();
        assertThat(end.path("handoff").path("productId").asLong()).isEqualTo(productId);
        assertThat(end.path("handoff").path("shopName").asText()).isNotBlank();
        String conversationNo = session.get("conversationNo").asText();

        String otherBuyer = registerBuyer("ai_other_" + suffix);
        call("POST", "/api/ai/messages/" + messageId + "/feedback", otherBuyer,
                Map.of("rating", "UP"), 404);
        call("POST", "/api/ai/messages/" + messageId + "/feedback", adminToken,
                Map.of("rating", "UP"), 403);
        call("POST", "/api/ai/messages/" + messageId + "/feedback", null,
                Map.of("rating", "UP"), 401);

        JsonNode down = data(call("POST", "/api/ai/messages/" + messageId + "/feedback", buyerToken,
                Map.of("rating", "DOWN", "reason", "回答不准确", "comment", "测试补充"), 200));
        assertThat(down.get("rating").asText()).isEqualTo("DOWN");
        assertThat(down.get("reason").asText()).isEqualTo("回答不准确");
        assertThat(down.get("comment").asText()).isEqualTo("测试补充");

        JsonNode messages = data(call("GET",
                "/api/ai/conversations/" + conversationNo + "/messages?page=1&size=50",
                buyerToken, null, 200));
        JsonNode saved = null;
        for (JsonNode item : messages.get("records")) {
            if (item.get("id").asLong() == messageId) {
                saved = item;
            }
        }
        assertThat(saved).isNotNull();
        assertThat(saved.path("feedback").path("rating").asText()).isEqualTo("DOWN");

        JsonNode up = data(call("POST", "/api/ai/messages/" + messageId + "/feedback", buyerToken,
                Map.of("rating", "UP"), 200));
        assertThat(up.get("rating").asText()).isEqualTo("UP");
        assertThat(up.get("reason").asText()).isEmpty();
        assertThat(up.get("comment").asText()).isEmpty();

        JsonNode stats = data(call("GET", "/api/admin/ai/stats?days=7", adminToken, null, 200));
        assertThat(stats.get("today").get("feedbackUp").asLong()).isGreaterThanOrEqualTo(1);
        JsonNode feedbackList = data(call("GET", "/api/admin/ai/feedback?limit=20", adminToken, null, 200));
        assertThat(feedbackList.isArray()).isTrue();
        boolean foundFeedback = false;
        for (JsonNode item : feedbackList) {
            if (item.get("messageId").asLong() == messageId) {
                foundFeedback = true;
                assertThat(item.get("rating").asText()).isEqualTo("UP");
                assertThat(item.get("messageContent").asText()).isNotBlank();
            }
        }
        assertThat(foundFeedback).isTrue();

        String noContext = chatWithContext(buyerToken, "转人工", null);
        assertThat(streamText(noContext)).contains("我的订单");
        assertThat(noContext).doesNotContain("\"handoff\"");
    }

    private JsonNode waitForLatestOrder(String token) throws Exception {
        for (int i = 0; i < 50; i++) {
            JsonNode orders = data(call("GET", "/api/orders?page=1&size=10", token, null, 200));
            if (orders.has("records") && orders.get("records").size() > 0) {
                JsonNode latest = orders.get("records").get(0);
                if ("PENDING_PAYMENT".equals(latest.path("status").asText())) {
                    return latest;
                }
            }
            Thread.sleep(200);
        }
        throw new AssertionError("AI order was not persisted in time");
    }

    private static boolean isNullField(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull();
    }

    private boolean pointsCheckedToday(String token) throws Exception {
        JsonNode overview = data(call("GET", "/api/points/overview", token, null, 200));
        return overview.path("checkin").path("checkedToday").asBoolean();
    }

    private long createCoupon(String adminToken, String suffix) throws Exception {
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "AI测试券-" + suffix);
        body.put("thresholdAmount", new BigDecimal("50.00"));
        body.put("discountAmount", new BigDecimal("10.00"));
        body.put("totalQuantity", 10);
        body.put("claimStart", now.minusHours(1).format(formatter));
        body.put("claimEnd", now.plusDays(2).format(formatter));
        body.put("validStart", now.minusHours(1).format(formatter));
        body.put("validEnd", now.plusDays(3).format(formatter));
        body.put("description", "AI 测试优惠券");
        return data(call("POST", "/api/admin/coupons", adminToken, body, 200)).get("id").asLong();
    }

    private String registerBuyer(String username) throws Exception {
        String phone = "137" + String.format("%08d",
                Math.abs((username + System.nanoTime()).hashCode()) % 100_000_000);
        call("POST", "/api/auth/sms-code", null, Map.of("phone", phone), 200);
        call("POST", "/api/auth/register", null, Map.of(
                "username", username, "phone", phone, "smsCode", "111111",
                "password", "pass1234", "nickname", "AI测试买家"), 200);
        return login(username, "pass1234");
    }

    private String streamText(String sse) {
        StringBuilder text = new StringBuilder();
        for (String line : sse.split("\n")) {
            if (line.startsWith("data:")) {
                try {
                    JsonNode node = objectMapper.readTree(line.substring(5).trim());
                    if (node.has("delta")) {
                        text.append(node.get("delta").asText());
                    }
                } catch (Exception ignored) {
                    // non-JSON data lines are ignored
                }
            }
        }
        return text.toString();
    }

    private long count(String table, Long conversationId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE conversation_id = ?", Long.class, conversationId);
        return count == null ? 0 : count;
    }

    private JsonNode streamEvent(String sse, String eventName) throws Exception {
        String[] lines = sse.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.equals("event:" + eventName) || line.equals("event: " + eventName)) {
                for (int j = i + 1; j < lines.length; j++) {
                    String dataLine = lines[j].trim();
                    if (dataLine.startsWith("data:")) {
                        return objectMapper.readTree(dataLine.substring(5).trim());
                    }
                }
            }
        }
        throw new AssertionError("Missing SSE event " + eventName + " in response: " + sse);
    }

    private String chatWithContext(String token, String message, Long productId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", message);
        if (productId != null) {
            body.put("productId", productId);
        }
        HttpResponse<String> response = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/ai/chat"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(40))
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private String chat(String token, String conversationNo, String message) throws Exception {
        Map<String, Object> body = conversationNo == null
                ? Map.of("message", message)
                : Map.of("conversationNo", conversationNo, "message", message);
        HttpResponse<String> response = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/ai/chat"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(40))
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private String confirm(String token, String actionNo, boolean approved) throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/ai/actions/" + actionNo + "/confirm"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(40))
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(Map.of("approved", approved))))
                .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private String login(String username, String password) throws Exception {
        return data(call("POST", "/api/auth/login", null,
                Map.of("username", username, "password", password), 200))
                .get("accessToken").asText();
    }

    private JsonNode call(String method, String path, String token, Object body, int expectedStatus)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(25));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(
                    objectMapper.writeValueAsString(body), StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> response = http.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).as(method + " " + path + " -> " + response.body())
                .isEqualTo(expectedStatus);
        return objectMapper.readTree(response.body());
    }

    private static JsonNode data(JsonNode envelope) {
        return envelope.get("data");
    }

    private static String extractFirst(String text, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        assertThat(matcher.find()).as("pattern not found: " + regex + " in " + text).isTrue();
        return matcher.group(1);
    }
}
