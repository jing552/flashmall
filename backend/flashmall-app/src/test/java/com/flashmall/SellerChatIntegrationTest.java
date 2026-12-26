package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.chat.vo.ChatEventView;
import com.flashmall.chat.websocket.StompAuthChannelInterceptor;
import com.flashmall.chat.websocket.StompPrincipal;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.review.entity.Review;
import com.flashmall.review.mapper.ReviewMapper;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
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
class SellerChatIntegrationTest extends ApiTestSupport {

    @MockitoBean
    private OrderTimeoutPublisher orderTimeoutPublisher;

    @MockitoBean
    private OrderCreatePublisher orderCreatePublisher;

    @MockitoBean
    private SimpMessagingTemplate messagingTemplate;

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
    private ProductSkuMapper productSkuMapper;

    @Autowired
    private ReviewMapper reviewMapper;

    @Autowired
    private StompAuthChannelInterceptor stompAuthChannelInterceptor;

    @Test
    void sellerProvisioningAndProductIsolationWork() throws Exception {
        String adminToken = adminToken();
        String buyerToken = loginToken(registerUser(), "pass1234");

        expectError(get("/api/admin/sellers"), null, 401, 40100, "未登录或登录已过期");
        expectError(get("/api/admin/sellers"), buyerToken, 403, 40300, "无权限执行该操作");
        expectError(post("/api/admin/sellers"), buyerToken, 403, 40300, "无权限执行该操作",
                sellerBody("blocked_seller", "blocked_shop"));

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String seller1Username = "seller1_" + suffix;
        String seller2Username = "seller2_" + suffix;
        String shop1Name = "店铺一-" + suffix;
        String shop2Name = "店铺二-" + suffix;
        JsonNode seller1 = okData(post("/api/admin/sellers"), adminToken,
                sellerBody(seller1Username, shop1Name));
        JsonNode seller2 = okData(post("/api/admin/sellers"), adminToken,
                sellerBody(seller2Username, shop2Name));
        long seller1UserId = seller1.get("userId").asLong();
        long seller1ShopId = seller1.get("shopId").asLong();
        long seller2ShopId = seller2.get("shopId").asLong();
        assertThat(seller1.get("username").asText()).isEqualTo(seller1Username);
        assertThat(seller1.get("shopName").asText()).isEqualTo(shop1Name);
        assertThat(seller1.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(seller1.get("productCount").asLong()).isZero();

        expectError(post("/api/admin/sellers"), adminToken, 409, 40900, "该账号已被注册，请直接登录或更换账号",
                sellerBody(seller1Username, "另一个店铺-" + suffix));
        expectError(post("/api/admin/sellers"), adminToken, 409, 40900, "店铺名称已存在",
                sellerBody("another_" + suffix, shop1Name));
        expectError(post("/api/admin/sellers"), adminToken, 400, 40000, "店铺名称不能为空",
                Map.of("username", "bad_" + suffix, "password", "pass1234", "shopName", "  "));

        JsonNode sellerPage = okData(get("/api/admin/sellers?page=1&size=10&keyword=" + suffix),
                adminToken, null);
        assertThat(sellerPage.get("total").asLong()).isEqualTo(2);

        JsonNode seller1Login = login(seller1Username, "pass1234");
        assertThat(seller1Login.get("user").get("role").asText()).isEqualTo("SELLER");
        String seller1Token = seller1Login.get("accessToken").asText();
        String seller2Token = loginToken(seller2Username, "pass1234");

        expectError(get("/api/admin/dashboard/overview"), seller1Token, 403, 40300, "无权限执行该操作");
        expectError(get("/api/seller/products"), buyerToken, 403, 40300, "无权限执行该操作");
        expectError(get("/api/seller/products"), adminToken, 403, 40300, "无权限执行该操作");
        assertThat(okData(get("/api/chat/unread-count"), seller1Token, null).get("count").asLong()).isZero();
        expectError(get("/api/seller/products"), null, 401, 40100, "未登录或登录已过期");

        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "卖家分类-" + suffix, "sortOrder", 1)).get("id").asLong();

        JsonNode created = okData(post("/api/seller/products"), seller1Token,
                productBody(categoryId, "卖家一商品-" + suffix, "99.00", 10));
        long product1Id = created.get("id").asLong();
        assertThat(created.get("shopId").asLong()).isEqualTo(seller1ShopId);
        assertThat(created.get("shopName").asText()).isEqualTo(shop1Name);
        assertThat(created.get("status").asText()).isEqualTo("OFF_SHELF");

        assertThat(okData(get("/api/seller/products"), seller1Token, null).get("total").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/seller/products"), seller2Token, null).get("total").asLong()).isZero();

        expectError(get("/api/seller/products/" + product1Id), seller2Token, 404, 40400, "商品不存在");
        expectError(put("/api/seller/products/" + product1Id), seller2Token, 404, 40400, "商品不存在",
                productUpdateBody(categoryId, "越权修改", "55.00"));
        expectError(patch("/api/seller/products/" + product1Id + "/status"), seller2Token,
                404, 40400, "商品不存在", Map.of("status", "ON_SALE"));
        expectError(get("/api/seller/products/" + product1Id + "/inventory"), seller2Token,
                404, 40400, "商品不存在");
        expectError(put("/api/seller/products/" + product1Id + "/inventory"), seller2Token,
                404, 40400, "商品不存在", Map.of("stock", 1));

        JsonNode updated = okData(put("/api/seller/products/" + product1Id), seller1Token,
                productUpdateBody(categoryId, "卖家一商品改-" + suffix, "109.00"));
        assertThat(updated.get("name").asText()).isEqualTo("卖家一商品改-" + suffix);
        assertThat(updated.get("price").decimalValue()).isEqualByComparingTo("109.00");

        JsonNode published = okData(patch("/api/seller/products/" + product1Id + "/status"), seller1Token,
                Map.of("status", "ON_SALE"));
        assertThat(published.get("status").asText()).isEqualTo("ON_SALE");

        JsonNode publicPage = okData(get("/api/products?keyword=卖家一商品改-" + suffix), null, null);
        assertThat(publicPage.get("total").asLong()).isEqualTo(1);
        JsonNode publicProduct = publicPage.get("records").get(0);
        assertThat(publicProduct.get("shopId").asLong()).isEqualTo(seller1ShopId);
        assertThat(publicProduct.get("shopName").asText()).isEqualTo(shop1Name);
        assertThat(okData(get("/api/products/" + product1Id), null, null).get("shopName").asText())
                .isEqualTo(shop1Name);

        JsonNode inventory = okData(put("/api/seller/products/" + product1Id + "/inventory"), seller1Token,
                Map.of("stock", 25));
        assertThat(inventory.get("stock").asInt()).isEqualTo(25);
        assertThat(okData(get("/api/products/" + product1Id), null, null).get("stock").asInt()).isEqualTo(25);

        JsonNode seller2Product = okData(post("/api/seller/products"), seller2Token,
                productBody(categoryId, "卖家二商品-" + suffix, "45.00", 8));
        long product2Id = seller2Product.get("id").asLong();
        assertThat(seller2Product.get("shopId").asLong()).isEqualTo(seller2ShopId);
        okData(patch("/api/seller/products/" + product2Id + "/status"), seller2Token,
                Map.of("status", "ON_SALE"));

        JsonNode adminProducts = okData(get("/api/admin/products?keyword=" + suffix + "&size=20"),
                adminToken, null);
        assertThat(adminProducts.get("total").asLong()).isEqualTo(2);
        assertThat(adminProducts.get("records").findValuesAsText("shopName"))
                .containsExactlyInAnyOrder(shop1Name, shop2Name);
        okData(put("/api/admin/products/" + product1Id), adminToken,
                productUpdateBody(categoryId, "平台管理修改-" + suffix, "119.00"));
        assertThat(okData(get("/api/seller/products/" + product1Id), seller1Token, null)
                .get("name").asText()).isEqualTo("平台管理修改-" + suffix);
        assertThat(seller1UserId).isPositive();
    }

    @Test
    void sellerReviewReplyIsolationWorks() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String shop1Name = "评价店铺一-" + suffix;
        String shop2Name = "评价店铺二-" + suffix;
        JsonNode seller1 = okData(post("/api/admin/sellers"), adminToken,
                sellerBody("revseller1_" + suffix, shop1Name));
        JsonNode seller2 = okData(post("/api/admin/sellers"), adminToken,
                sellerBody("revseller2_" + suffix, shop2Name));
        String seller1Token = loginToken("revseller1_" + suffix, "pass1234");
        String seller2Token = loginToken("revseller2_" + suffix, "pass1234");
        String buyerUsername = registerUser();
        JsonNode buyerLogin = login(buyerUsername, "pass1234");
        String buyerToken = buyerLogin.get("accessToken").asText();
        long buyerId = buyerLogin.get("user").get("id").asLong();

        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "评价卖家分类-" + suffix, "sortOrder", 1)).get("id").asLong();
        long product1Id = createPublishedProduct(adminToken, categoryId, "评价商品一-" + suffix, "80.00", 5);
        long product2Id = createPublishedProduct(adminToken, categoryId, "评价商品二-" + suffix, "60.00", 5);
        // 商品通过管理员接口创建归属管理员默认店铺；卖家评价权限使用自己创建的商品测试
        JsonNode seller1Product = okData(post("/api/seller/products"), seller1Token,
                productBody(categoryId, "卖家评价商品一-" + suffix, "80.00", 5));
        long seller1ProductId = seller1Product.get("id").asLong();
        okData(patch("/api/seller/products/" + seller1ProductId + "/status"), seller1Token,
                Map.of("status", "ON_SALE"));
        JsonNode seller2Product = okData(post("/api/seller/products"), seller2Token,
                productBody(categoryId, "卖家评价商品二-" + suffix, "60.00", 5));
        long seller2ProductId = seller2Product.get("id").asLong();
        okData(patch("/api/seller/products/" + seller2ProductId + "/status"), seller2Token,
                Map.of("status", "ON_SALE"));
        assertThat(product1Id).isNotEqualTo(seller1ProductId);
        assertThat(product2Id).isNotEqualTo(seller2ProductId);

        LocalDateTime now = LocalDateTime.now();
        Order order1 = insertOrder(buyerId, "COMPLETED", "80.00", now);
        Order order2 = insertOrder(buyerId, "COMPLETED", "60.00", now);
        long item1 = insertOrderItem(order1.getId(), seller1ProductId, "卖家评价商品一", "80.00");
        long item2 = insertOrderItem(order2.getId(), seller2ProductId, "卖家评价商品二", "60.00");
        long review1 = insertReview(order1.getId(), item1, seller1ProductId, buyerId, 5, "商品一很好用");
        long review2 = insertReview(order2.getId(), item2, seller2ProductId, buyerId, 4, "商品二还不错");

        JsonNode seller1Page = okData(get("/api/seller/reviews?page=1&size=10"), seller1Token, null);
        assertThat(seller1Page.get("total").asLong()).isEqualTo(1);
        assertThat(seller1Page.get("records").get(0).get("id").asLong()).isEqualTo(review1);
        assertThat(okData(get("/api/seller/reviews?productId=" + seller2ProductId), seller1Token, null)
                .get("total").asLong()).isZero();

        expectError(put("/api/seller/reviews/" + review2 + "/reply"), seller1Token,
                404, 40400, "评价不存在", Map.of("content", "越权回复"));
        expectError(delete("/api/seller/reviews/" + review2 + "/reply"), seller1Token,
                404, 40400, "评价不存在");
        expectError(put("/api/seller/reviews/" + review1 + "/reply"), seller1Token,
                400, 40000, "回复内容不能为空", Map.of("content", "   "));

        JsonNode replied = okData(put("/api/seller/reviews/" + review1 + "/reply"), seller1Token,
                Map.of("content", "感谢支持，欢迎再次购买！"));
        assertThat(replied.get("replyContent").asText()).isEqualTo("感谢支持，欢迎再次购买！");
        assertThat(replied.hasNonNull("repliedAt")).isTrue();
        assertThat(reviewMapper.selectById(review1).getRepliedBy()).isEqualTo(seller1.get("userId").asLong());
        assertThat(okData(get("/api/products/" + seller1ProductId + "/reviews"), null, null)
                .get("reviews").get("records").get(0).get("replyContent").asText())
                .isEqualTo("感谢支持，欢迎再次购买！");
        assertThat(okData(get("/api/seller/reviews?replied=true"), seller1Token, null).get("total").asLong())
                .isEqualTo(1);
        assertThat(okData(get("/api/seller/reviews?replied=false"), seller1Token, null).get("total").asLong())
                .isZero();

        JsonNode seller2Page = okData(get("/api/seller/reviews?page=1&size=10"), seller2Token, null);
        assertThat(seller2Page.get("total").asLong()).isEqualTo(1);
        assertThat(seller2Page.get("records").get(0).get("id").asLong()).isEqualTo(review2);
        okData(put("/api/seller/reviews/" + review2 + "/reply"), seller2Token,
                Map.of("content", "感谢反馈，我们会继续改进"));

        JsonNode adminPage = okData(get("/api/admin/reviews?page=1&size=20&productId=" + seller1ProductId),
                adminToken, null);
        assertThat(adminPage.get("total").asLong()).isEqualTo(1);
        JsonNode adminEdited = okData(put("/api/admin/reviews/" + review1 + "/reply"), adminToken,
                Map.of("content", "平台管理员补充回复"));
        assertThat(adminEdited.get("replyContent").asText()).isEqualTo("平台管理员补充回复");
        JsonNode sellerDeleted = okData(delete("/api/seller/reviews/" + review2 + "/reply"), seller2Token, null);
        assertThat(sellerDeleted.has("replyContent")).isFalse();
    }

    @Test
    void buyerSellerChatFlowWorks() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        JsonNode seller1 = okData(post("/api/admin/sellers"), adminToken,
                sellerBody("chatseller1_" + suffix, "聊天店铺一-" + suffix));
        JsonNode seller2 = okData(post("/api/admin/sellers"), adminToken,
                sellerBody("chatseller2_" + suffix, "聊天店铺二-" + suffix));
        long seller1UserId = seller1.get("userId").asLong();
        String seller1Token = loginToken("chatseller1_" + suffix, "pass1234");
        String seller2Token = loginToken("chatseller2_" + suffix, "pass1234");

        String buyer1Username = registerUser();
        JsonNode buyer1Login = login(buyer1Username, "pass1234");
        String buyer1Token = buyer1Login.get("accessToken").asText();
        long buyer1Id = buyer1Login.get("user").get("id").asLong();
        String buyer2Token = loginToken(registerUser(), "pass1234");

        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "聊天分类-" + suffix, "sortOrder", 1)).get("id").asLong();
        JsonNode shop1Product = okData(post("/api/seller/products"), seller1Token,
                productBody(categoryId, "聊天商品一-" + suffix, "99.00", 5));
        long product1Id = shop1Product.get("id").asLong();
        okData(patch("/api/seller/products/" + product1Id + "/status"), seller1Token,
                Map.of("status", "ON_SALE"));
        JsonNode shop2Product = okData(post("/api/seller/products"), seller2Token,
                productBody(categoryId, "聊天商品二-" + suffix, "59.00", 5));
        long product2Id = shop2Product.get("id").asLong();
        okData(patch("/api/seller/products/" + product2Id + "/status"), seller2Token,
                Map.of("status", "ON_SALE"));
        long offShelfProduct = okData(post("/api/seller/products"), seller1Token,
                productBody(categoryId, "下架聊天商品-" + suffix, "10.00", 1)).get("id").asLong();

        JsonNode conversation = okData(post("/api/chat/conversations"), buyer1Token,
                Map.of("productId", product1Id));
        long conversationId = conversation.get("id").asLong();
        assertThat(conversation.get("shopId").asLong()).isEqualTo(seller1.get("shopId").asLong());
        assertThat(conversation.get("shopName").asText()).isEqualTo("聊天店铺一-" + suffix);
        assertThat(conversation.get("productName").asText()).isEqualTo("聊天商品一-" + suffix);
        assertThat(conversation.get("unreadCount").asInt()).isZero();
        assertThat(okData(post("/api/chat/conversations"), buyer1Token, Map.of("productId", product1Id))
                .get("id").asLong()).isEqualTo(conversationId);
        expectError(post("/api/chat/conversations"), buyer1Token, 404, 40400, "商品不存在或已下架",
                Map.of("productId", offShelfProduct));

        JsonNode otherConversation = okData(post("/api/chat/conversations"), buyer1Token,
                Map.of("productId", product2Id));
        long otherConversationId = otherConversation.get("id").asLong();
        JsonNode buyer2Conversation = okData(post("/api/chat/conversations"), buyer2Token,
                Map.of("productId", product1Id));
        long buyer2ConversationId = buyer2Conversation.get("id").asLong();
        assertThat(buyer2ConversationId).isNotEqualTo(conversationId);

        expectError(get("/api/chat/conversations/" + buyer2ConversationId + "/messages"), buyer1Token,
                404, 40400, "会话不存在");
        expectError(post("/api/chat/conversations/" + buyer2ConversationId + "/messages"), buyer1Token,
                404, 40400, "会话不存在", Map.of("content", "越权消息"));
        expectError(get("/api/seller/chat/conversations/" + otherConversationId + "/messages"), seller1Token,
                404, 40400, "会话不存在");
        expectError(get("/api/seller/chat/conversations/" + conversationId + "/messages"), seller2Token,
                404, 40400, "会话不存在");
        expectError(post("/api/seller/chat/conversations/" + conversationId + "/messages"), seller2Token,
                404, 40400, "会话不存在", Map.of("content", "越权卖家消息"));

        clearInvocations(messagingTemplate);
        expectError(post("/api/chat/conversations/" + conversationId + "/messages"), buyer1Token,
                400, 40000, "消息内容不能为空", Map.of("content", "   "));
        expectError(post("/api/chat/conversations/" + conversationId + "/messages"), buyer1Token,
                400, 40000, "消息内容不能超过 1000 个字符", Map.of("content", "a".repeat(1001)));

        JsonNode sent = okData(post("/api/chat/conversations/" + conversationId + "/messages"), buyer1Token,
                Map.of("content", "  你好，请问有现货吗？  "));
        long firstMessageId = sent.get("id").asLong();
        assertThat(sent.get("content").asText()).isEqualTo("你好，请问有现货吗？");
        assertThat(sent.get("senderId").asLong()).isEqualTo(buyer1Id);
        assertThat(sent.get("senderRole").asText()).isEqualTo("USER");
        assertThat(sent.get("conversationId").asLong()).isEqualTo(conversationId);

        ArgumentCaptor<ChatEventView> eventCaptor = ArgumentCaptor.forClass(ChatEventView.class);
        verify(messagingTemplate, atLeastOnce()).convertAndSendToUser(
                eq(String.valueOf(seller1UserId)), eq("/queue/chat"), eventCaptor.capture());
        assertThat(eventCaptor.getAllValues())
                .anySatisfy(event -> {
                    assertThat(event.type()).isEqualTo("MESSAGE");
                    assertThat(event.conversation().id()).isEqualTo(conversationId);
                    assertThat(event.conversation().unreadCount()).isEqualTo(1);
                    assertThat(event.message().content()).isEqualTo("你好，请问有现货吗？");
                });
        verify(messagingTemplate, atLeastOnce()).convertAndSendToUser(
                eq(String.valueOf(buyer1Id)), eq("/queue/chat"), any(ChatEventView.class));

        assertThat(okData(get("/api/seller/chat/unread-count"), seller1Token, null).get("count").asLong())
                .isEqualTo(1);
        assertThat(okData(get("/api/chat/unread-count"), buyer1Token, null).get("count").asLong()).isZero();

        JsonNode sellerConversations = okData(get("/api/seller/chat/conversations?page=1&size=20"),
                seller1Token, null);
        assertThat(sellerConversations.get("total").asLong()).isEqualTo(2);
        JsonNode sellerConv = findById(sellerConversations.get("records"), conversationId);
        assertThat(sellerConv.get("buyerId").asLong()).isEqualTo(buyer1Id);
        assertThat(sellerConv.get("buyerUsername").asText()).isEqualTo(buyer1Username);
        assertThat(sellerConv.get("lastMessage").asText()).isEqualTo("你好，请问有现货吗？");
        assertThat(sellerConv.get("unreadCount").asInt()).isEqualTo(1);

        JsonNode sellerMessages = okData(get("/api/seller/chat/conversations/" + conversationId
                + "/messages?limit=20"), seller1Token, null);
        assertThat(sellerMessages).hasSize(1);
        assertThat(sellerMessages.get(0).get("content").asText()).isEqualTo("你好，请问有现货吗？");

        JsonNode reply = okData(post("/api/seller/chat/conversations/" + conversationId + "/messages"),
                seller1Token, Map.of("content", "有现货，欢迎下单～"));
        assertThat(reply.get("senderId").asLong()).isEqualTo(seller1UserId);
        assertThat(reply.get("senderRole").asText()).isEqualTo("SELLER");

        assertThat(okData(get("/api/chat/unread-count"), buyer1Token, null).get("count").asLong()).isEqualTo(1);
        assertThat(okData(get("/api/seller/chat/unread-count"), seller1Token, null).get("count").asLong()).isZero();
        JsonNode buyerConversations = okData(get("/api/chat/conversations?page=1&size=20"), buyer1Token, null);
        assertThat(buyerConversations.get("total").asLong()).isEqualTo(2);
        JsonNode buyerConv = findById(buyerConversations.get("records"), conversationId);
        assertThat(buyerConv.get("shopName").asText()).isEqualTo("聊天店铺一-" + suffix);
        assertThat(buyerConv.get("unreadCount").asInt()).isEqualTo(1);
        assertThat(buyerConv.get("lastMessage").asText()).isEqualTo("有现货，欢迎下单～");

        JsonNode incremental = okData(get("/api/chat/conversations/" + conversationId
                + "/messages?afterId=" + firstMessageId), buyer1Token, null);
        assertThat(incremental).hasSize(1);
        assertThat(incremental.get(0).get("senderRole").asText()).isEqualTo("SELLER");
        assertThat(incremental.get(0).get("content").asText()).isEqualTo("有现货，欢迎下单～");

        JsonNode markedRead = okData(post("/api/chat/conversations/" + conversationId + "/read"),
                buyer1Token, null);
        assertThat(markedRead.get("unreadCount").asInt()).isZero();
        assertThat(okData(get("/api/chat/unread-count"), buyer1Token, null).get("count").asLong()).isZero();
        okData(post("/api/seller/chat/conversations/" + conversationId + "/read"), seller1Token, null);
        assertThat(okData(get("/api/seller/chat/conversations/" + otherConversationId + "/messages"),
                seller2Token, null)).isEmpty();
        assertThat(okData(get("/api/seller/chat/unread-count"), seller2Token, null).get("count").asLong()).isZero();
    }

    @Test
    void stompConnectInterceptorAuthenticatesJwt() throws Exception {
        String buyerToken = loginToken(registerUser(), "pass1234");

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setNativeHeader("Authorization", "Bearer " + buyerToken);
        accessor.setLeaveMutable(true);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        Message<?> result = stompAuthChannelInterceptor.preSend(message, null);
        StompHeaderAccessor resultAccessor = MessageHeaderAccessor.getAccessor(result, StompHeaderAccessor.class);
        assertThat(resultAccessor).isNotNull();
        assertThat(resultAccessor.getUser()).isInstanceOf(StompPrincipal.class);
        StompPrincipal principal = (StompPrincipal) resultAccessor.getUser();
        assertThat(principal.getUserId()).isPositive();
        assertThat(principal.getRole()).isEqualTo("USER");

        StompHeaderAccessor missingToken = StompHeaderAccessor.create(StompCommand.CONNECT);
        Message<byte[]> invalidMessage = MessageBuilder.createMessage(new byte[0], missingToken.getMessageHeaders());
        assertThatThrownBy(() -> stompAuthChannelInterceptor.preSend(invalidMessage, null))
                .isInstanceOf(MessagingException.class)
                .hasMessage("未登录或登录已过期");

        StompHeaderAccessor invalidToken = StompHeaderAccessor.create(StompCommand.CONNECT);
        invalidToken.setNativeHeader("Authorization", "Bearer invalid-token");
        Message<byte[]> badMessage = MessageBuilder.createMessage(new byte[0], invalidToken.getMessageHeaders());
        assertThatThrownBy(() -> stompAuthChannelInterceptor.preSend(badMessage, null))
                .isInstanceOf(MessagingException.class)
                .hasMessage("未登录或登录已过期");
    }

    private JsonNode findById(JsonNode records, long id) {
        for (JsonNode record : records) {
            if (record.get("id").asLong() == id) {
                return record;
            }
        }
        throw new AssertionError("Record not found: " + id);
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

    private Map<String, Object> productUpdateBody(long categoryId, String name, String price) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", name + " 描述");
        body.put("imageUrl", "");
        body.put("price", new BigDecimal(price));
        return body;
    }

    private long createPublishedProduct(String adminToken, long categoryId, String name, String price, int stock)
            throws Exception {
        Map<String, Object> body = productBody(categoryId, name, price, stock);
        long productId = okData(post("/api/admin/products"), adminToken, body).get("id").asLong();
        okData(patch("/api/admin/products/" + productId + "/status"), adminToken, Map.of("status", "ON_SALE"));
        return productId;
    }

    private Order insertOrder(long userId, String status, String totalAmount, LocalDateTime now) {
        Order order = new Order();
        order.setOrderNo("FM" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        order.setUserId(userId);
        order.setStatus(status);
        order.setTotalAmount(new BigDecimal(totalAmount));
        order.setReceiverName("聊天测试");
        order.setReceiverPhone("13800138000");
        order.setReceiverAddress("上海市测试路 1 号");
        order.setPaidAt(now);
        order.setCompletedAt(now);
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderMapper.insert(order);
        return order;
    }

    private long insertOrderItem(long orderId, long productId, String productName, String price) {
        ProductSku defaultSku = defaultSkuOf(productId);
        OrderItem item = new OrderItem();
        item.setOrderId(orderId);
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

    private long insertReview(long orderId, long orderItemId, long productId, long userId, int rating,
                              String content) {
        Review review = new Review();
        review.setOrderId(orderId);
        review.setOrderItemId(orderItemId);
        review.setProductId(productId);
        review.setUserId(userId);
        review.setRating(rating);
        review.setContent(content);
        LocalDateTime now = LocalDateTime.now();
        review.setCreatedAt(now);
        review.setUpdatedAt(now);
        reviewMapper.insert(review);
        return review.getId();
    }
}
