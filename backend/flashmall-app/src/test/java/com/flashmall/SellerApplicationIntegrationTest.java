package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.messaging.simp.SimpMessagingTemplate;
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
class SellerApplicationIntegrationTest extends ApiTestSupport {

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

    @Test
    void sellerApplicationApprovalEnablesSellerAndKeepsBuyerFeatures() throws Exception {
        String adminToken = adminToken();
        String buyerUsername = registerUser();
        JsonNode buyerLogin = login(buyerUsername, "pass1234");
        String buyerToken = buyerLogin.get("accessToken").asText();
        long buyerId = buyerLogin.get("user").get("id").asLong();

        JsonNode none = expectOk(get("/api/seller-applications/me"), buyerToken, null, 200);
        assertThat(none.hasNonNull("data")).isFalse();

        expectError(post("/api/seller-applications"), buyerToken, 400, 40000, "请填写店铺名称",
                Map.of("shopName", "   "));

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String shopName = "申请店铺-" + suffix;
        JsonNode application = okData(post("/api/seller-applications"), buyerToken,
                Map.of("shopName", shopName, "description", "主营精选好物"));
        long applicationId = application.get("id").asLong();
        assertThat(application.get("userId").asLong()).isEqualTo(buyerId);
        assertThat(application.get("username").asText()).isEqualTo(buyerUsername);
        assertThat(application.get("status").asText()).isEqualTo("PENDING");

        expectError(post("/api/seller-applications"), buyerToken, 409, 40900,
                "你已提交开店申请，请耐心等待审核",
                Map.of("shopName", "另一个店铺-" + suffix));

        String anotherUsername = registerUser();
        String anotherToken = loginToken(anotherUsername, "pass1234");
        expectError(post("/api/seller-applications"), anotherToken, 409, 40900,
                "该店铺名称正在审核中，请换一个", Map.of("shopName", shopName));

        JsonNode adminApplications = okData(get("/api/admin/seller-applications?status=PENDING&keyword=" + suffix),
                adminToken, null);
        assertThat(adminApplications.get("total").asLong()).isEqualTo(1);
        assertThat(adminApplications.get("records").get(0).get("id").asLong()).isEqualTo(applicationId);

        expectError(post("/api/admin/seller-applications/" + applicationId + "/approve"), buyerToken,
                403, 40300, "无权限执行该操作");
        expectError(get("/api/seller/products"), buyerToken, 403, 40300, "无权限执行该操作");

        JsonNode approved = okData(post("/api/admin/seller-applications/" + applicationId + "/approve"),
                adminToken, null);
        assertThat(approved.get("status").asText()).isEqualTo("APPROVED");
        assertThat(approved.hasNonNull("reviewedAt")).isTrue();
        expectError(post("/api/admin/seller-applications/" + applicationId + "/approve"), adminToken,
                409, 40900, "该申请已处理，请刷新后重试");

        JsonNode sellerLogin = login(buyerUsername, "pass1234");
        assertThat(sellerLogin.get("user").get("role").asText()).isEqualTo("SELLER");
        long shopId = sellerLogin.get("user").get("shopId").asLong();
        assertThat(shopId).isPositive();
        String sellerToken = sellerLogin.get("accessToken").asText();

        JsonNode me = okData(get("/api/auth/me"), sellerToken, null);
        assertThat(me.get("role").asText()).isEqualTo("SELLER");
        assertThat(me.get("shopId").asLong()).isEqualTo(shopId);
        assertThat(okData(get("/api/seller/products"), sellerToken, null).get("total").asLong()).isZero();
        assertThat(okData(get("/api/chat/conversations?page=1&size=10"), sellerToken, null)
                .get("total").asLong()).isZero();
        assertThat(okData(get("/api/chat/unread-count"), sellerToken, null).get("count").asLong()).isZero();

        JsonNode approvalNotice = okData(get("/api/notifications?page=1&size=10"), sellerToken, null)
                .get("records").get(0);
        assertThat(approvalNotice.get("type").asText()).isEqualTo("SELLER_APPLICATION");
        assertThat(approvalNotice.get("title").asText()).isEqualTo("开店申请已通过");

        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "申请分类-" + suffix, "sortOrder", 1)).get("id").asLong();
        JsonNode ownProduct = okData(post("/api/seller/products"), sellerToken,
                productBody(categoryId, "卖家自己的商品-" + suffix, "88.00", 5));
        long ownProductId = ownProduct.get("id").asLong();
        assertThat(ownProduct.get("shopId").asLong()).isEqualTo(shopId);
        okData(patch("/api/seller/products/" + ownProductId + "/status"), sellerToken,
                Map.of("status", "ON_SALE"));

        expectError(post("/api/cart/items"), sellerToken, 400, 40000,
                "不能购买自己店铺的商品，请选择其他商品",
                Map.of("productId", ownProductId, "quantity", 1));
        expectError(post("/api/chat/conversations"), sellerToken, 400, 40000,
                "不能和自己店铺发起会话，请选择其他店铺的商品咨询",
                Map.of("productId", ownProductId));
        expectError(post("/api/orders").header("Idempotency-Key", "self-" + UUID.randomUUID()), sellerToken,
                400, 40000, "不能购买自己店铺的商品，请移除后再下单",
                orderBody(List.of(cartItem(ownProductId, 1))));

        long otherProductId = createPublishedAdminProduct(adminToken, categoryId, "其他店铺商品-" + suffix);
        JsonNode cart = okData(post("/api/cart/items"), sellerToken,
                Map.of("productId", otherProductId, "quantity", 1));
        assertThat(cart.get("totalQuantity").asInt()).isEqualTo(1);
        expectOk(delete("/api/cart"), sellerToken, null, 200);

        JsonNode sellerPage = okData(get("/api/admin/sellers?page=1&size=10&keyword=" + buyerUsername),
                adminToken, null);
        assertThat(sellerPage.get("total").asLong()).isEqualTo(1);
        assertThat(sellerPage.get("records").get(0).get("shopId").asLong()).isEqualTo(shopId);
    }

    @Test
    void sellerApplicationRejectAndReapplyWorks() throws Exception {
        String adminToken = adminToken();
        String buyerUsername = registerUser();
        String buyerToken = loginToken(buyerUsername, "pass1234");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        String existingShopName = "已有店铺-" + suffix;
        okData(post("/api/admin/sellers"), adminToken, sellerBody("exist_" + suffix, existingShopName));
        expectError(post("/api/seller-applications"), buyerToken, 409, 40900,
                "店铺名称已存在，请换一个", Map.of("shopName", existingShopName));

        String firstShopName = "驳回店铺-" + suffix;
        JsonNode application = okData(post("/api/seller-applications"), buyerToken,
                Map.of("shopName", firstShopName, "description", "第一次申请"));
        long applicationId = application.get("id").asLong();

        expectError(post("/api/admin/seller-applications/" + applicationId + "/reject"), adminToken,
                400, 40000, "请填写驳回原因", Map.of("reviewRemark", "   "));
        JsonNode rejected = okData(post("/api/admin/seller-applications/" + applicationId + "/reject"),
                adminToken, Map.of("reviewRemark", "店铺名称与简介需要更清晰"));
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("reviewRemark").asText()).isEqualTo("店铺名称与简介需要更清晰");

        expectError(post("/api/admin/seller-applications/" + applicationId + "/reject"), adminToken,
                409, 40900, "该申请已处理，请刷新后重试", Map.of("reviewRemark", "重复审核"));

        JsonNode mine = okData(get("/api/seller-applications/me"), buyerToken, null);
        assertThat(mine.get("status").asText()).isEqualTo("REJECTED");
        assertThat(mine.get("reviewRemark").asText()).isEqualTo("店铺名称与简介需要更清晰");
        JsonNode profile = okData(get("/api/auth/me"), buyerToken, null);
        assertThat(profile.get("role").asText()).isEqualTo("USER");
        assertThat(profile.hasNonNull("shopId")).isFalse();

        JsonNode rejectNotice = okData(get("/api/notifications?page=1&size=10"), buyerToken, null)
                .get("records").get(0);
        assertThat(rejectNotice.get("type").asText()).isEqualTo("SELLER_APPLICATION");
        assertThat(rejectNotice.get("title").asText()).isEqualTo("开店申请未通过");
        assertThat(rejectNotice.get("content").asText()).contains("店铺名称与简介需要更清晰");
        assertThat(rejectNotice.get("link").asText()).isEqualTo("/account/seller-application");

        JsonNode rejectedPage = okData(get("/api/admin/seller-applications?status=REJECTED&keyword="
                + buyerUsername), adminToken, null);
        assertThat(rejectedPage.get("total").asLong()).isEqualTo(1);
        assertThat(rejectedPage.get("records").get(0).get("id").asLong()).isEqualTo(applicationId);

        String secondShopName = "重新申请店铺-" + suffix;
        JsonNode reapplied = okData(post("/api/seller-applications"), buyerToken,
                Map.of("shopName", secondShopName, "description", "完善后的申请资料"));
        assertThat(reapplied.get("status").asText()).isEqualTo("PENDING");
        assertThat(reapplied.get("shopName").asText()).isEqualTo(secondShopName);
    }

    @Test
    void publicShopHomeExposesShopInfoAndFiltersOnSaleProducts() throws Exception {
        String adminToken = adminToken();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "店铺主页分类-" + suffix, "sortOrder", 1)).get("id").asLong();

        String sellerUsername = "shop_home_" + suffix;
        String shopName = "主页店铺-" + suffix;
        okData(post("/api/admin/sellers"), adminToken, sellerBody(sellerUsername, shopName));
        JsonNode sellerLogin = login(sellerUsername, "pass1234");
        long shopId = sellerLogin.get("user").get("shopId").asLong();
        String sellerToken = sellerLogin.get("accessToken").asText();

        JsonNode onSale = okData(post("/api/seller/products"), sellerToken,
                productBody(categoryId, "主页在售商品-" + suffix, "59.00", 8));
        long onSaleId = onSale.get("id").asLong();
        okData(patch("/api/seller/products/" + onSaleId + "/status"), sellerToken,
                Map.of("status", "ON_SALE"));
        okData(post("/api/seller/products"), sellerToken,
                productBody(categoryId, "主页下架商品-" + suffix, "69.00", 8));

        long otherProductId = createPublishedAdminProduct(adminToken, categoryId, "其他店铺商品-" + suffix);

        JsonNode shop = okData(get("/api/shops/" + shopId), null, null);
        assertThat(shop.get("id").asLong()).isEqualTo(shopId);
        assertThat(shop.get("name").asText()).isEqualTo(shopName);
        assertThat(shop.get("description").asText()).isEqualTo(shopName + "简介");
        assertThat(shop.get("productCount").asInt()).isEqualTo(1);
        assertThat(shop.has("sellerUserId")).isFalse();
        assertThat(shop.has("status")).isFalse();
        expectError(get("/api/shops/99999999"), null, 404, 40400, "店铺不存在");

        JsonNode shopList = okData(get("/api/shops"), null, null);
        assertThat(shopList).anySatisfy(item -> {
            assertThat(item.get("id").asLong()).isEqualTo(shopId);
            assertThat(item.get("name").asText()).isEqualTo(shopName);
            assertThat(item.get("productCount").asInt()).isEqualTo(1);
            assertThat(item.has("sellerUserId")).isFalse();
            assertThat(item.has("status")).isFalse();
        });
        JsonNode filteredShops = okData(get("/api/shops?keyword=" + shopName), null, null);
        assertThat(filteredShops).hasSize(1);
        assertThat(filteredShops.get(0).get("id").asLong()).isEqualTo(shopId);
        assertThat(okData(get("/api/shops?keyword=不存在店铺-" + suffix), null, null)).isEmpty();

        JsonNode shopProducts = okData(get("/api/products?shopId=" + shopId + "&page=1&size=10"), null, null);
        assertThat(shopProducts.get("total").asLong()).isEqualTo(1);
        JsonNode onlyProduct = shopProducts.get("records").get(0);
        assertThat(onlyProduct.get("id").asLong()).isEqualTo(onSaleId);
        assertThat(onlyProduct.get("shopId").asLong()).isEqualTo(shopId);
        assertThat(onlyProduct.get("shopName").asText()).isEqualTo(shopName);
        JsonNode shopCategoryProducts = okData(get("/api/products?shopId=" + shopId + "&categoryId=" + categoryId),
                null, null);
        assertThat(shopCategoryProducts.get("total").asLong()).isEqualTo(1);
        assertThat(shopCategoryProducts.get("records").get(0).get("id").asLong()).isEqualTo(onSaleId);
        assertThat(okData(get("/api/products?shopId=" + shopId + "&categoryId=99999999"), null, null)
                .get("total").asLong()).isZero();

        // 店铺过滤与关键字查询互不串缓存
        JsonNode filteredMiss = okData(get("/api/products?shopId=" + shopId + "&keyword=其他店铺商品-" + suffix),
                null, null);
        assertThat(filteredMiss.get("total").asLong()).isZero();
        JsonNode unfilteredHit = okData(get("/api/products?keyword=其他店铺商品-" + suffix), null, null);
        assertThat(unfilteredHit.get("total").asLong()).isEqualTo(1);
        assertThat(unfilteredHit.get("records").get(0).get("id").asLong()).isEqualTo(otherProductId);
        JsonNode shopProductsAgain = okData(get("/api/products?shopId=" + shopId + "&page=1&size=10&sort=price_asc"),
                null, null);
        assertThat(shopProductsAgain.get("total").asLong()).isEqualTo(1);
        assertThat(shopProductsAgain.get("records").get(0).get("id").asLong()).isEqualTo(onSaleId);

        long otherShopId = okData(get("/api/products/" + otherProductId), null, null).get("shopId").asLong();
        JsonNode otherShopProducts = okData(get("/api/products?shopId=" + otherShopId + "&page=1&size=100"),
                null, null);
        assertThat(otherShopProducts.get("records")).anySatisfy(item ->
                assertThat(item.get("id").asLong()).isEqualTo(otherProductId));
        assertThat(otherShopProducts.get("records")).allSatisfy(item ->
                assertThat(item.get("shopId").asLong()).isEqualTo(otherShopId));
    }

    private long createPublishedAdminProduct(String adminToken, long categoryId, String name) throws Exception {
        JsonNode created = okData(post("/api/admin/products"), adminToken,
                productBody(categoryId, name, "39.00", 10));
        long productId = created.get("id").asLong();
        okData(patch("/api/admin/products/" + productId + "/status"), adminToken,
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

    private Map<String, Object> cartItem(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private Map<String, Object> orderBody(List<Map<String, Object>> items) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("receiverName", "测试买家");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区测试路 1 号");
        return body;
    }
}
