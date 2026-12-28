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
import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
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
class NotificationContentIntegrationTest extends ApiTestSupport {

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
    private OrderSubOrderMapper orderSubOrderMapper;

    @Autowired
    private ProductSkuMapper productSkuMapper;

    @Test
    void siteContentAdminAndPublicFlowWorks() throws Exception {
        JsonNode publicBanners = okData(get("/api/site-contents?type=BANNER"), null, null);
        assertThat(publicBanners).hasSize(3);
        assertThat(publicBanners.get(0).get("title").asText()).isEqualTo("数码焕新季");
        assertThat(publicBanners.get(0).get("imageUrl").asText()).isEqualTo("/demo-products/keyboard.jpg");
        assertThat(publicBanners.get(0).get("linkUrl").asText()).isEqualTo("/products/1");
        assertThat(okData(get("/api/site-contents?type=ANNOUNCEMENT"), null, null)).hasSize(1);
        assertThat(okData(get("/api/site-contents?type=POPUP"), null, null)).hasSize(1);
        expectError(get("/api/site-contents?type=BAD"), null, 400, 40000, "不支持的内容类型: BAD");

        String adminToken = adminToken();
        String buyerToken = loginToken(registerUser(), "pass1234");
        expectError(get("/api/admin/site-contents"), buyerToken, 403, 40300, "无权限执行该操作");
        expectError(post("/api/admin/site-contents"), buyerToken, 403, 40300, "无权限执行该操作",
                contentBody("BANNER", "越权内容"));

        JsonNode page = okData(get("/api/admin/site-contents?page=1&size=20"), adminToken, null);
        assertThat(page.get("total").asLong()).isEqualTo(5);
        assertThat(okData(get("/api/admin/site-contents?type=POPUP"), adminToken, null)
                .get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/admin/site-contents?keyword=年终"), adminToken, null)
                .get("total").asLong()).isEqualTo(1);

        expectError(post("/api/admin/site-contents"), adminToken, 400, 40000, "标题不能为空",
                contentBody("BANNER", "   "));
        expectError(post("/api/admin/site-contents"), adminToken, 400, 40000, "不支持的内容类型: BAD",
                contentBody("BAD", "非法类型"));
        expectError(post("/api/admin/site-contents"), adminToken, 400, 40000, "公告/弹窗内容不能为空",
                contentBody("ANNOUNCEMENT", "公告标题"));
        expectError(post("/api/admin/site-contents"), adminToken, 400, 40000,
                "链接地址格式不正确，需以 /、http:// 或 https:// 开头",
                Map.of("type", "BANNER", "title", "坏链接", "linkUrl", "javascript:alert(1)"));
        Map<String, Object> reversedTime = contentBody("BANNER", "时间倒置");
        reversedTime.put("startAt", "2027-01-02T10:00:00");
        reversedTime.put("endAt", "2027-01-01T10:00:00");
        expectError(post("/api/admin/site-contents"), adminToken, 400, 40000, "开始时间不能晚于结束时间",
                reversedTime);

        Map<String, Object> futureBody = contentBody("BANNER", "未来活动");
        futureBody.put("imageUrl", "/demo-products/table-lamp.jpg");
        futureBody.put("linkUrl", "/products/4");
        futureBody.put("linkText", "查看台灯");
        futureBody.put("sortOrder", 0);
        futureBody.put("startAt", LocalDateTime.now().plusDays(2).withNano(0).toString());
        JsonNode future = okData(post("/api/admin/site-contents"), adminToken, futureBody);
        assertThat(future.get("enabled").asBoolean()).isTrue();
        assertThat(okData(get("/api/site-contents?type=BANNER"), null, null).findValuesAsText("title"))
                .doesNotContain("未来活动");

        Map<String, Object> expiredBody = contentBody("BANNER", "过期活动");
        expiredBody.put("endAt", LocalDateTime.now().minusDays(1).withNano(0).toString());
        long expiredId = okData(post("/api/admin/site-contents"), adminToken, expiredBody).get("id").asLong();
        assertThat(okData(get("/api/site-contents?type=BANNER"), null, null).findValuesAsText("title"))
                .doesNotContain("过期活动");

        Map<String, Object> activeBody = contentBody("ANNOUNCEMENT", "测试公告");
        activeBody.put("content", "这是一条用于测试的新公告内容");
        activeBody.put("sortOrder", 0);
        activeBody.put("linkUrl", "/products/2");
        activeBody.put("linkText", "查看耳机");
        JsonNode created = okData(post("/api/admin/site-contents"), adminToken, activeBody);
        long createdId = created.get("id").asLong();
        assertThat(created.get("type").asText()).isEqualTo("ANNOUNCEMENT");
        assertThat(created.get("enabled").asBoolean()).isTrue();

        JsonNode publicAnnouncements = okData(get("/api/site-contents?type=ANNOUNCEMENT"), null, null);
        assertThat(publicAnnouncements).hasSize(2);
        assertThat(publicAnnouncements.get(0).get("title").asText()).isEqualTo("测试公告");

        Map<String, Object> updateBody = contentBody("ANNOUNCEMENT", "测试公告已更新");
        updateBody.put("content", "更新后的公告内容");
        JsonNode updated = okData(put("/api/admin/site-contents/" + createdId), adminToken, updateBody);
        assertThat(updated.get("title").asText()).isEqualTo("测试公告已更新");
        assertThat(okData(get("/api/site-contents?type=ANNOUNCEMENT"), null, null).get(0)
                .get("title").asText()).isEqualTo("测试公告已更新");

        JsonNode disabled = okData(patch("/api/admin/site-contents/" + createdId + "/status"), adminToken,
                Map.of("enabled", false));
        assertThat(disabled.get("enabled").asBoolean()).isFalse();
        assertThat(okData(get("/api/site-contents?type=ANNOUNCEMENT"), null, null)).hasSize(1);
        assertThat(okData(get("/api/admin/site-contents?enabled=false"), adminToken, null)
                .get("total").asLong()).isEqualTo(1);

        expectError(get("/api/admin/site-contents/99999999"), adminToken, 404, 40400, "内容不存在");
        expectError(put("/api/admin/site-contents/99999999"), adminToken, 404, 40400, "内容不存在",
                contentBody("BANNER", "不存在"));
        expectError(delete("/api/admin/site-contents/99999999"), adminToken, 404, 40400, "内容不存在");

        okData(delete("/api/admin/site-contents/" + createdId), adminToken, null);
        okData(delete("/api/admin/site-contents/" + expiredId), adminToken, null);
        okData(delete("/api/admin/site-contents/" + future.get("id").asLong()), adminToken, null);
        assertThat(okData(get("/api/admin/site-contents?page=1&size=20"), adminToken, null)
                .get("total").asLong()).isEqualTo(5);
    }

    @Test
    void notificationCenterCoversOrdersReviewsAndChat() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String buyerUsername = "notify_buyer_" + suffix;
        String buyerPhone = uniquePhone();
        sendRegisterSmsCode(buyerPhone);
        JsonNode buyerLogin = expectOk(post("/api/auth/register"), null,
                Map.of("username", buyerUsername, "phone", buyerPhone, "smsCode", "111111",
                        "password", "pass1234", "nickname", "通知买家"), 200)
                .get("data");
        long buyerId = buyerLogin.get("id").asLong();
        JsonNode buyerAuth = login(buyerUsername, "pass1234");
        String buyerToken = buyerAuth.get("accessToken").asText();

        expectError(get("/api/notifications"), null, 401, 40100, "未登录或登录已过期");
        expectError(get("/api/notifications/unread-count"), null, 401, 40100, "未登录或登录已过期");
        assertThat(okData(get("/api/notifications?page=1&size=10"), buyerToken, null).get("total").asLong())
                .isZero();
        assertThat(okData(get("/api/notifications/unread-count"), buyerToken, null).get("count").asLong())
                .isZero();

        // 订单支付 / 发货 / 完成 / 取消通知
        JsonNode seller = okData(post("/api/admin/sellers"), adminToken,
                sellerBody("notify_seller_" + suffix, "通知测试店铺-" + suffix));
        long sellerUserId = seller.get("userId").asLong();
        String sellerToken = loginToken("notify_seller_" + suffix, "pass1234");
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "通知分类-" + suffix, "sortOrder", 1)).get("id").asLong();
        JsonNode product = okData(post("/api/seller/products"), sellerToken,
                productBody(categoryId, "通知测试商品-" + suffix, "66.00", 5));
        long productId = product.get("id").asLong();
        okData(patch("/api/seller/products/" + productId + "/status"), sellerToken, Map.of("status", "ON_SALE"));

        JsonNode productDetail = okData(get("/api/products/" + productId), null, null);
        long shopId = productDetail.get("shopId").asLong();
        String shopName = productDetail.get("shopName").asText();
        LocalDateTime now = LocalDateTime.now();
        Order order = insertOrder(buyerId, "PENDING_PAYMENT", "66.00", now);
        OrderSubOrder subOrder = insertSubOrder(order.getId(), shopId, shopName, "66.00", "PENDING_PAYMENT", now);
        insertOrderItem(order.getId(), productId, "通知测试商品-" + suffix, "66.00", subOrder.getId());
        long orderId = order.getId();
        long subOrderId = subOrder.getId();
        okData(post("/api/orders/" + orderId + "/pay"), buyerToken, null);
        okData(post("/api/seller/orders/" + subOrderId + "/ship"), sellerToken, null);
        okData(post("/api/orders/" + orderId + "/sub-orders/" + subOrderId + "/confirm"), buyerToken, null);
        Order cancelledOrder = insertOrder(buyerId, "PENDING_PAYMENT", "18.00", now);
        okData(post("/api/orders/" + cancelledOrder.getId() + "/cancel"), buyerToken, null);

        JsonNode sellerPaidNotices = okData(get("/api/notifications?page=1&size=20"), sellerToken, null);
        JsonNode sellerPaidNotice = findNotice(sellerPaidNotices.get("records"), "SELLER_ORDER_PAID");
        assertThat(sellerPaidNotice.get("title").asText()).isEqualTo("收到新订单");
        assertThat(sellerPaidNotice.get("content").asText()).contains("通知测试店铺-" + suffix);
        assertThat(sellerPaidNotice.get("link").asText()).isEqualTo("/seller/orders");

        assertThat(okData(get("/api/notifications/unread-count"), buyerToken, null).get("count").asLong())
                .isEqualTo(4);
        JsonNode buyerNotifications = okData(get("/api/notifications?page=1&size=20"), buyerToken, null);
        assertThat(buyerNotifications.get("total").asLong()).isEqualTo(4);
        assertThat(buyerNotifications.get("records").findValuesAsText("type"))
                .containsExactly("ORDER_CANCELLED", "ORDER_COMPLETED", "ORDER_SHIPPED", "ORDER_PAID");
        JsonNode paidNotice = buyerNotifications.get("records").get(3);
        assertThat(paidNotice.get("title").asText()).isEqualTo("订单支付成功");
        assertThat(paidNotice.get("read").asBoolean()).isFalse();
        assertThat(paidNotice.get("link").asText()).isEqualTo("/orders/" + orderId);
        assertThat(okData(get("/api/notifications?unreadOnly=true"), buyerToken, null).get("total").asLong())
                .isEqualTo(4);

        long firstNoticeId = paidNotice.get("id").asLong();
        JsonNode readNotice = okData(post("/api/notifications/" + firstNoticeId + "/read"), buyerToken, null);
        assertThat(readNotice.get("read").asBoolean()).isTrue();
        assertThat(readNotice.hasNonNull("readAt")).isTrue();
        assertThat(okData(get("/api/notifications/unread-count"), buyerToken, null).get("count").asLong())
                .isEqualTo(3);
        assertThat(okData(get("/api/notifications?unreadOnly=true"), buyerToken, null).get("total").asLong())
                .isEqualTo(3);
        JsonNode batchRead = okData(post("/api/notifications/read-all"), buyerToken, null);
        assertThat(batchRead.get("updated").asLong()).isEqualTo(3);
        assertThat(okData(get("/api/notifications/unread-count"), buyerToken, null).get("count").asLong())
                .isZero();
        assertThat(okData(post("/api/notifications/read-all"), buyerToken, null).get("updated").asLong())
                .isZero();

        // 评价与回复通知
        Order completedOrder = insertOrder(buyerId, "COMPLETED", "88.00", now);
        long itemId = insertOrderItem(completedOrder.getId(), productId, "通知测试商品-" + suffix, "88.00");
        JsonNode review = okData(post("/api/orders/" + completedOrder.getId() + "/items/" + itemId + "/review"),
                buyerToken, Map.of("rating", 5, "content", "包装很好，使用体验不错"));
        long reviewId = review.get("id").asLong();

        JsonNode sellerNotices = okData(get("/api/notifications?page=1&size=20"), sellerToken, null);
        JsonNode reviewReceived = findNotice(sellerNotices.get("records"), "REVIEW_RECEIVED");
        assertThat(reviewReceived.get("title").asText()).isEqualTo("收到新的商品评价");
        assertThat(reviewReceived.get("content").asText()).contains("通知测试商品-" + suffix);
        assertThat(reviewReceived.get("link").asText()).isEqualTo("/seller/reviews?productId=" + productId);

        expectError(post("/api/notifications/" + reviewReceived.get("id").asLong() + "/read"), buyerToken,
                404, 40400, "通知不存在");

        okData(put("/api/seller/reviews/" + reviewId + "/reply"), sellerToken,
                Map.of("content", "感谢您的认可，欢迎再次购买！"));
        JsonNode buyerAfterReply = okData(get("/api/notifications?page=1&size=20"), buyerToken, null);
        JsonNode reviewReply = findNotice(buyerAfterReply.get("records"), "REVIEW_REPLY");
        assertThat(reviewReply.get("title").asText()).isEqualTo("商家回复了你的评价");
        assertThat(reviewReply.get("content").asText()).contains("感谢您的认可");
        assertThat(reviewReply.get("link").asText()).isEqualTo("/products/" + productId);
        assertThat(okData(get("/api/notifications/unread-count"), buyerToken, null).get("count").asLong())
                .isEqualTo(1);

        // 编辑已有回复不应重复生成通知
        okData(put("/api/seller/reviews/" + reviewId + "/reply"), sellerToken,
                Map.of("content", "感谢您的认可，我们会继续努力！"));
        JsonNode buyerAfterEdit = okData(get("/api/notifications?page=1&size=50"), buyerToken, null);
        long replyCount = 0;
        for (JsonNode record : buyerAfterEdit.get("records")) {
            if ("REVIEW_REPLY".equals(record.get("type").asText())) replyCount++;
        }
        assertThat(replyCount).isEqualTo(1);

        // 聊天离线提醒与未读合并
        JsonNode conversation = okData(post("/api/chat/conversations"), buyerToken,
                Map.of("productId", productId));
        long conversationId = conversation.get("id").asLong();
        okData(post("/api/chat/conversations/" + conversationId + "/messages"), buyerToken,
                Map.of("content", "第一条离线消息"));
        okData(post("/api/chat/conversations/" + conversationId + "/messages"), buyerToken,
                Map.of("content", "第二条离线消息"));

        JsonNode sellerAfterChat = okData(get("/api/notifications?page=1&size=50"), sellerToken, null);
        JsonNode chatNotice = findNotice(sellerAfterChat.get("records"), "CHAT_MESSAGE");
        assertThat(chatNotice.get("title").asText()).isEqualTo("收到新的买家咨询");
        assertThat(chatNotice.get("content").asText()).contains("第二条离线消息");
        assertThat(chatNotice.get("link").asText()).isEqualTo("/seller/chat?conversationId=" + conversationId);
        long sellerChatCount = 0;
        for (JsonNode record : sellerAfterChat.get("records")) {
            if ("CHAT_MESSAGE".equals(record.get("type").asText())) sellerChatCount++;
        }
        assertThat(sellerChatCount).isEqualTo(1);
        assertThat(sellerUserId).isPositive();

        okData(post("/api/seller/chat/conversations/" + conversationId + "/messages"), sellerToken,
                Map.of("content", "卖家离线回复"));
        JsonNode buyerAfterChat = okData(get("/api/notifications?page=1&size=50"), buyerToken, null);
        JsonNode buyerChatNotice = findNotice(buyerAfterChat.get("records"), "CHAT_MESSAGE");
        assertThat(buyerChatNotice.get("title").asText()).isEqualTo("收到新的聊天消息");
        assertThat(buyerChatNotice.get("content").asText()).contains("卖家离线回复");
        assertThat(buyerChatNotice.get("link").asText()).isEqualTo("/messages?conversationId=" + conversationId);
        assertThat(okData(get("/api/notifications/unread-count"), buyerToken, null).get("count").asLong())
                .isEqualTo(2);

        // 已读会话后，对应聊天通知自动已读
        okData(post("/api/chat/conversations/" + conversationId + "/read"), buyerToken, null);
        JsonNode buyerFinal = okData(get("/api/notifications?page=1&size=50"), buyerToken, null);
        JsonNode buyerChatAfterRead = findNotice(buyerFinal.get("records"), "CHAT_MESSAGE");
        assertThat(buyerChatAfterRead.get("read").asBoolean()).isTrue();
        assertThat(okData(get("/api/notifications/unread-count"), buyerToken, null).get("count").asLong())
                .isEqualTo(1);

        okData(post("/api/seller/chat/conversations/" + conversationId + "/read"), sellerToken, null);
        JsonNode sellerFinal = okData(get("/api/notifications?page=1&size=50"), sellerToken, null);
        JsonNode sellerChatAfterRead = findNotice(sellerFinal.get("records"), "CHAT_MESSAGE");
        assertThat(sellerChatAfterRead.get("read").asBoolean()).isTrue();

        expectError(get("/api/notifications?page=0"), buyerToken, 400, 40000, "页码不能小于 1");
        expectError(get("/api/notifications?size=101"), buyerToken, 400, 40000, "每页数量不能超过 100");
    }

    private JsonNode findNotice(JsonNode records, String type) {
        for (JsonNode record : records) {
            if (type.equals(record.get("type").asText())) {
                return record;
            }
        }
        throw new AssertionError("Notification not found for type " + type);
    }

    private Map<String, Object> contentBody(String type, String title) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("title", title);
        return body;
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

    private Map<String, Object> productBody(long categoryId, String name, String price, int stock) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", name + " 描述");
        body.put("imageUrl", "");
        body.put("price", new BigDecimal(price));
        body.put("stock", stock);
        return body;
    }

    private Order insertOrder(long userId, String status, String totalAmount, LocalDateTime now) {
        Order order = new Order();
        order.setOrderNo("FM" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        order.setUserId(userId);
        order.setStatus(status);
        order.setTotalAmount(new BigDecimal(totalAmount));
        order.setOriginalAmount(new BigDecimal(totalAmount));
        order.setDiscountAmount(new BigDecimal("0.00"));
        order.setReceiverName("通知测试");
        order.setReceiverPhone("13800138000");
        order.setReceiverAddress("上海市测试路 1 号");
        if ("COMPLETED".equals(status)) {
            order.setPaidAt(now);
            order.setCompletedAt(now);
        }
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderMapper.insert(order);
        return order;
    }

    private OrderSubOrder insertSubOrder(long orderId, long shopId, String shopName, String amount,
                                         String status, LocalDateTime now) {
        OrderSubOrder subOrder = new OrderSubOrder();
        subOrder.setOrderId(orderId);
        subOrder.setSubOrderNo("FM-SUB-" + UUID.randomUUID().toString().substring(0, 12));
        subOrder.setShopId(shopId);
        subOrder.setShopName(shopName);
        subOrder.setStatus(status);
        subOrder.setOriginalAmount(new BigDecimal(amount));
        subOrder.setDiscountAmount(new BigDecimal("0.00"));
        subOrder.setTotalAmount(new BigDecimal(amount));
        subOrder.setCreatedAt(now);
        subOrder.setUpdatedAt(now);
        orderSubOrderMapper.insert(subOrder);
        return subOrder;
    }

    private long insertOrderItem(long orderId, long productId, String productName, String price) {
        return insertOrderItem(orderId, productId, productName, price, null);
    }

    private long insertOrderItem(long orderId, long productId, String productName, String price,
                                 Long subOrderId) {
        ProductSku defaultSku = defaultSkuOf(productId);
        OrderItem item = new OrderItem();
        item.setOrderId(orderId);
        item.setSubOrderId(subOrderId);
        item.setProductId(productId);
        item.setSkuId(defaultSku.getId());
        item.setSkuName(defaultSku.getSpecSummary());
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
}
