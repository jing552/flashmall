package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.search.service.HotSearchService;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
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
@AutoConfigureObservability
@Testcontainers
class CoreApiIntegrationTest extends ApiTestSupport {

    @MockitoBean
    private OrderTimeoutPublisher orderTimeoutPublisher;

    @MockitoBean
    private OrderCreatePublisher orderCreatePublisher;

    @Autowired
    private StringRedisTemplate redisTemplate;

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
    void anonymousAndRoleAccessAreProtected() throws Exception {
        expectError(get("/api/orders"), null, 401, 40100, "未登录或登录已过期");
        expectError(get("/api/admin/categories"), null, 401, 40100, "未登录或登录已过期");
        expectError(get("/api/auth/me"), "invalid-token", 401, 40100, "未登录或登录已过期");

        String userToken = login(registerUser(), "pass1234").get("accessToken").asText();
        expectError(get("/api/admin/categories"), userToken, 403, 40300, "无权限执行该操作");
    }

    @Test
    void authLifecycleWorks() throws Exception {
        String username = uniqueUsername();
        String phone = uniquePhone();
        sendRegisterSmsCode(phone);
        JsonNode registered = expectOk(post("/api/auth/register"), null, Map.of(
                "username", username,
                "phone", phone,
                "smsCode", "111111",
                "password", "pass1234",
                "nickname", "测试用户"), 200).get("data");
        assertThat(registered.get("username").asText()).isEqualTo(username);
        assertThat(registered.get("phone").asText()).isEqualTo(phone);
        assertThat(registered.get("nickname").asText()).isEqualTo("测试用户");
        assertThat(registered.get("role").asText()).isEqualTo("USER");
        assertThat(registered.has("passwordHash")).isFalse();

        expectError(post("/api/auth/register"), null, 409, 40900, "该账号已被注册，请直接登录或更换账号",
                Map.of("username", username, "phone", uniquePhone(), "smsCode", "111111", "password", "pass1234"));
        expectError(post("/api/auth/register"), null, 400, 40000, "账号长度需为 3-30 个字符",
                Map.of("username", "ab", "phone", uniquePhone(), "smsCode", "111111", "password", "pass1234"));
        expectError(post("/api/auth/register"), null, 400, 40000, "密码长度需为 6-64 个字符",
                Map.of("username", uniqueUsername(), "phone", uniquePhone(), "smsCode", "111111", "password", "123"));
        expectError(post("/api/auth/login"), null, 401, 40100, "账号或密码错误，请检查后重试",
                Map.of("username", username, "password", "wrong-password"));

        JsonNode loginData = login(username, "pass1234");
        String accessToken = loginData.get("accessToken").asText();
        String refreshToken = loginData.get("refreshToken").asText();
        assertThat(loginData.get("tokenType").asText()).isEqualTo("Bearer");
        assertThat(loginData.get("user").get("nickname").asText()).isEqualTo("测试用户");

        expectOk(get("/api/auth/me"), accessToken, null, 200);
        expectError(get("/api/auth/me"), refreshToken, 401, 40100, "未登录或登录已过期");

        JsonNode refreshed = expectOk(post("/api/auth/refresh"), null, Map.of("refreshToken", refreshToken), 200)
                .get("data");
        String newAccessToken = refreshed.get("accessToken").asText();
        String newRefreshToken = refreshed.get("refreshToken").asText();
        assertThat(newRefreshToken).isNotEqualTo(refreshToken);

        expectError(post("/api/auth/refresh"), null, 401, 40100, "刷新令牌无效或已过期",
                Map.of("refreshToken", refreshToken));
        expectOk(get("/api/auth/me"), newAccessToken, null, 200);

        expectOk(post("/api/auth/logout"), newAccessToken, Map.of("refreshToken", newRefreshToken), 200);
        expectError(get("/api/auth/me"), newAccessToken, 401, 40100, "未登录或登录已过期");
        expectError(post("/api/auth/refresh"), null, 401, 40100, "刷新令牌无效或已过期",
                Map.of("refreshToken", newRefreshToken));
    }

    @Test
    void phoneRegistrationAndLoginWork() throws Exception {
        String username = uniqueUsername();
        String phone = uniquePhone();

        expectError(post("/api/auth/sms-code"), null, 400, 40000, "请输入正确的 11 位手机号",
                Map.of("phone", "12345"));
        JsonNode sms = expectOk(post("/api/auth/sms-code"), null, Map.of("phone", phone), 200).get("data");
        assertThat(sms.get("demoCode").asText()).isEqualTo("111111");
        assertThat(sms.get("expiresIn").asInt()).isGreaterThan(0);
        assertThat(sms.get("resendAfter").asInt()).isGreaterThan(0);
        JsonNode resend = perform(post("/api/auth/sms-code"), null, Map.of("phone", phone), 429);
        assertThat(resend.get("code").asInt()).isEqualTo(42900);
        assertThat(resend.get("message").asText()).contains("验证码发送过于频繁，请");

        expectError(post("/api/auth/register"), null, 400, 40000, "验证码不能为空",
                Map.of("username", username, "phone", phone, "password", "pass1234"));
        expectError(post("/api/auth/register"), null, 400, 40000, "验证码不正确，请重新输入",
                Map.of("username", username, "phone", phone, "smsCode", "000000", "password", "pass1234"));
        JsonNode registered = expectOk(post("/api/auth/register"), null, Map.of(
                "username", username,
                "phone", phone,
                "smsCode", "111111",
                "password", "pass1234",
                "nickname", "手机用户"), 200).get("data");
        assertThat(registered.get("username").asText()).isEqualTo(username);
        assertThat(registered.get("phone").asText()).isEqualTo(phone);
        assertThat(registered.get("nickname").asText()).isEqualTo("手机用户");
        assertThat(registered.get("role").asText()).isEqualTo("USER");

        expectError(post("/api/auth/register"), null, 409, 40900, "该手机号已被注册，请直接登录或更换手机号",
                Map.of("username", uniqueUsername(), "phone", phone, "smsCode", "111111", "password", "pass1234"));
        expectError(post("/api/auth/register"), null, 409, 40900, "该账号已被使用，请更换账号",
                Map.of("username", phone, "phone", uniquePhone(), "smsCode", "111111", "password", "pass1234"));
        expectError(post("/api/auth/register"), null, 400, 40000, "验证码已失效，请重新获取",
                Map.of("username", uniqueUsername(), "phone", uniquePhone(), "smsCode", "111111",
                        "password", "pass1234"));
        expectError(post("/api/auth/sms-code"), null, 409, 40900, "该手机号已被注册，请直接登录或更换手机号",
                Map.of("phone", phone));

        JsonNode byAccount = login(username, "pass1234");
        JsonNode byPhone = login(phone, "pass1234");
        assertThat(byPhone.get("user").get("id").asLong())
                .isEqualTo(byAccount.get("user").get("id").asLong());
        assertThat(byPhone.get("user").get("username").asText()).isEqualTo(username);
        assertThat(byPhone.get("user").get("phone").asText()).isEqualTo(phone);
        expectError(post("/api/auth/login"), null, 401, 40100, "账号或密码错误，请检查后重试",
                Map.of("username", phone, "password", "wrong-password"));
        expectError(post("/api/auth/login"), null, 400, 40000, "账号或手机号不能为空",
                Map.of("username", " ", "password", "pass1234"));
    }

    @Test
    void passwordResetWithSmsCodeWorks() throws Exception {
        String username = uniqueUsername();
        String phone = uniquePhone();
        sendRegisterSmsCode(phone);
        expectOk(post("/api/auth/register"), null, Map.of("username", username, "phone", phone,
                "smsCode", "111111", "password", "pass1234"), 200);

        String unregisteredPhone = uniquePhone();
        expectError(post("/api/auth/password-reset/sms-code"), null, 404, 40400,
                "该手机号尚未注册，请核对手机号或先注册账号", Map.of("phone", unregisteredPhone));
        expectError(post("/api/auth/password-reset/sms-code"), null, 400, 40000,
                "请输入正确的 11 位手机号", Map.of("phone", "12345"));

        JsonNode code = expectOk(post("/api/auth/password-reset/sms-code"), null,
                Map.of("phone", phone), 200).get("data");
        assertThat(code.get("demoCode").asText()).isEqualTo("111111");
        JsonNode resend = perform(post("/api/auth/password-reset/sms-code"), null,
                Map.of("phone", phone), 429);
        assertThat(resend.get("code").asInt()).isEqualTo(42900);

        expectError(post("/api/auth/password-reset"), null, 400, 40000,
                "新密码长度需为 6-64 个字符",
                Map.of("phone", phone, "smsCode", "111111", "newPassword", "123"));
        expectError(post("/api/auth/password-reset"), null, 400, 40000,
                "验证码不正确，请重新输入",
                Map.of("phone", phone, "smsCode", "000000", "newPassword", "newpass123"));
        expectError(post("/api/auth/password-reset"), null, 400, 40000,
                "新密码不能与原密码相同",
                Map.of("phone", phone, "smsCode", "111111", "newPassword", "pass1234"));
        expectOk(post("/api/auth/password-reset"), null,
                Map.of("phone", phone, "smsCode", "111111", "newPassword", "newpass123"), 200);

        expectError(post("/api/auth/login"), null, 401, 40100,
                "账号或密码错误，请检查后重试",
                Map.of("username", username, "password", "pass1234"));
        JsonNode loggedIn = login(username, "newpass123");
        assertThat(loggedIn.get("user").get("phone").asText()).isEqualTo(phone);
        expectError(post("/api/auth/password-reset"), null, 400, 40000,
                "验证码已失效，请重新获取",
                Map.of("phone", phone, "smsCode", "111111", "newPassword", "another123"));
    }

    @Test
    void hotSearchMergesRedisRankingWithFallback() throws Exception {
        redisTemplate.delete(HotSearchService.HOT_SEARCH_KEY);
        JsonNode initial = okData(get("/api/search/hot?limit=8"), null, null);
        assertThat(initial).hasSize(8);
        assertThat(initial.get(0).asText()).isEqualTo("机械键盘");
        assertThat(initial.get(0).isTextual()).isTrue();

        expectError(post("/api/search/records"), null, 400, 40000, "请输入搜索关键词",
                Map.of("keyword", "   "));
        expectError(post("/api/search/records"), null, 400, 40000, "搜索关键词不能超过 50 个字符，请精简一下",
                Map.of("keyword", "a".repeat(51)));
        for (int i = 0; i < 3; i++) {
            expectOk(post("/api/search/records"), null, Map.of("keyword", " 咖啡 "), 200);
        }
        expectOk(post("/api/search/records"), null, Map.of("keyword", "鼠标"), 200);
        expectOk(post("/api/search/records"), null, Map.of("keyword", "鼠标"), 200);
        expectOk(post("/api/search/records"), null, Map.of("keyword", "新品测试词"), 200);

        JsonNode ranking = okData(get("/api/search/hot?limit=5"), null, null);
        assertThat(ranking).hasSize(5);
        assertThat(ranking.get(0).asText()).isEqualTo("咖啡");
        assertThat(ranking.get(1).asText()).isEqualTo("鼠标");
        assertThat(ranking.get(2).asText()).isEqualTo("新品测试词");
        assertThat(ranking.get(3).asText()).isEqualTo("机械键盘");
        assertThat(ranking.get(0).isObject()).isFalse();
        expectError(get("/api/search/hot?limit=0"), null, 400, 40000, "数量不能小于 1");
        expectError(get("/api/search/hot?limit=21"), null, 400, 40000, "数量不能超过 20");
    }

    @Test
    void productRecommendationsPrioritizeKeywordMatches() throws Exception {
        String adminToken = login("admin", "admin123").get("accessToken").asText();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "推荐分类-" + suffix, "sortOrder", 1)).get("id").asLong();
        long matchedId = okData(post("/api/admin/products"), adminToken,
                productBody(categoryId, "推荐好物咖啡-" + suffix, "匹配关键词", "", "39.90", 10)).get("id").asLong();
        okData(patch("/api/admin/products/" + matchedId + "/status"), adminToken, Map.of("status", "ON_SALE"));
        long otherId = okData(post("/api/admin/products"), adminToken,
                productBody(categoryId, "推荐好物键盘-" + suffix, "其他商品", "", "59.90", 10)).get("id").asLong();
        okData(patch("/api/admin/products/" + otherId + "/status"), adminToken, Map.of("status", "ON_SALE"));

        JsonNode matched = okData(get("/api/products/recommendations?keywords=" + suffix + "&limit=3"),
                null, null);
        assertThat(matched).isNotEmpty();
        assertThat(matched.get(0).get("id").asLong()).isIn(matchedId, otherId);
        JsonNode coffee = okData(get("/api/products/recommendations?keywords=" + suffix + ",咖啡&limit=3"),
                null, null);
        assertThat(coffee.get(0).get("id").asLong()).isEqualTo(matchedId);

        JsonNode fallback = okData(get("/api/products/recommendations?limit=5"), null, null);
        assertThat(fallback.size()).isLessThanOrEqualTo(5);
        assertThat(fallback.size()).isPositive();
        expectError(get("/api/products/recommendations?limit=0"), null, 400, 40000, "推荐数量不能小于 1");
        expectError(get("/api/products/recommendations?limit=25"), null, 400, 40000, "推荐数量不能超过 24");
    }

    @Test
    void adminCatalogFlowWorks() throws Exception {
        String adminToken = login("admin", "admin123").get("accessToken").asText();
        JsonNode admin = expectOk(get("/api/auth/me"), adminToken, null, 200).get("data");
        assertThat(admin.get("role").asText()).isEqualTo("ADMIN");

        String categoryName = "数码-" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode category = expectOk(post("/api/admin/categories"), adminToken,
                Map.of("name", categoryName, "sortOrder", 1), 200).get("data");
        long categoryId = category.get("id").asLong();
        assertThat(category.get("name").asText()).isEqualTo(categoryName);

        expectError(post("/api/admin/categories"), adminToken, 409, 40900, "分类名称已存在",
                Map.of("name", categoryName, "sortOrder", 2));

        JsonNode categories = expectOk(get("/api/categories"), null, null, 200).get("data");
        assertThat(categories.findValuesAsText("name")).contains(categoryName);

        JsonNode product = expectOk(post("/api/admin/products"), adminToken, productBody(
                categoryId, "机械键盘", "87 键热插拔", "https://example.com/keyboard.jpg", "199.90", 50), 200)
                .get("data");
        long productId = product.get("id").asLong();
        assertThat(product.get("name").asText()).isEqualTo("机械键盘");
        assertThat(product.get("status").asText()).isEqualTo("OFF_SHELF");
        assertThat(product.get("stock").asInt()).isEqualTo(50);
        assertThat(product.get("categoryName").asText()).isEqualTo(categoryName);

        expectError(get("/api/products/" + productId), null, 404, 40400, "商品不存在或已下架");
        assertThat(expectOk(get("/api/products?categoryId=" + categoryId), null, null, 200)
                .get("data").get("total").asLong()).isZero();

        expectError(post("/api/admin/products"), adminToken, 400, 40000, "价格必须大于 0",
                productBody(categoryId, "坏价格", "", "", "0", 1));
        expectError(put("/api/admin/products/" + productId + "/inventory"), adminToken, 400, 40000, "库存不能小于 0",
                Map.of("stock", -1));
        expectError(get("/api/admin/products?size=101"), adminToken, 400, 40000, "每页数量不能超过 100");

        JsonNode published = expectOk(patch("/api/admin/products/" + productId + "/status"), adminToken,
                Map.of("status", "ON_SALE"), 200).get("data");
        assertThat(published.get("status").asText()).isEqualTo("ON_SALE");

        JsonNode publicPage = expectOk(get("/api/products?categoryId=" + categoryId + "&keyword=键盘"),
                null, null, 200).get("data");
        assertThat(publicPage.get("total").asLong()).isEqualTo(1);
        JsonNode publicProduct = publicPage.get("records").get(0);
        assertThat(publicProduct.get("id").asLong()).isEqualTo(productId);
        assertThat(publicProduct.get("name").asText()).isEqualTo("机械键盘");
        assertThat(publicProduct.get("price").decimalValue()).isEqualByComparingTo("199.90");
        assertThat(publicProduct.get("description").asText()).isEqualTo("87 键热插拔");
        assertThat(publicProduct.get("imageUrl").asText()).isEqualTo("https://example.com/keyboard.jpg");

        JsonNode publicDetail = expectOk(get("/api/products/" + productId), null, null, 200).get("data");
        assertThat(publicDetail.get("stock").asInt()).isEqualTo(50);
        assertThat(redisTemplate.keys("flashmall:cache:product:*:detail:" + productId)).isNotEmpty();
        JsonNode publicDetailCached = expectOk(get("/api/products/" + productId), null, null, 200).get("data");
        assertThat(publicDetailCached.get("name").asText()).isEqualTo("机械键盘");
        JsonNode publicPageCached = expectOk(get("/api/products?categoryId=" + categoryId + "&keyword=键盘"),
                null, null, 200).get("data");
        assertThat(publicPageCached.get("records").get(0).get("stock").asInt()).isEqualTo(50);
        assertThat(redisTemplate.keys("flashmall:cache:product:*:list:*")).isNotEmpty();

        JsonNode inventory = expectOk(get("/api/admin/products/" + productId + "/inventory"), adminToken, null, 200)
                .get("data");
        assertThat(inventory.get("stock").asInt()).isEqualTo(50);
        JsonNode updatedInventory = expectOk(put("/api/admin/products/" + productId + "/inventory"), adminToken,
                Map.of("stock", 35), 200).get("data");
        assertThat(updatedInventory.get("stock").asInt()).isEqualTo(35);
        assertThat(expectOk(get("/api/products/" + productId), null, null, 200).get("data").get("stock").asInt())
                .isEqualTo(35);

        JsonNode updated = expectOk(put("/api/admin/products/" + productId), adminToken,
                productUpdateBody(categoryId, "机械键盘 Pro", "87 键热插拔", "https://example.com/keyboard-pro.jpg",
                        "229.00"), 200).get("data");
        assertThat(updated.get("name").asText()).isEqualTo("机械键盘 Pro");
        assertThat(updated.get("price").decimalValue()).isEqualByComparingTo("229.00");
        JsonNode publicAfterUpdate = expectOk(get("/api/products/" + productId), null, null, 200).get("data");
        assertThat(publicAfterUpdate.get("name").asText()).isEqualTo("机械键盘 Pro");
        assertThat(publicAfterUpdate.get("price").decimalValue()).isEqualByComparingTo("229.00");
        assertThat(publicAfterUpdate.get("stock").asInt()).isEqualTo(35);

        JsonNode adminPage = expectOk(get("/api/admin/products?page=1&size=10&categoryId=" + categoryId
                + "&status=ON_SALE&keyword=Pro"), adminToken, null, 200).get("data");
        assertThat(adminPage.get("total").asLong()).isEqualTo(1);
        assertThat(adminPage.get("records").get(0).get("stock").asInt()).isEqualTo(35);

        expectError(delete("/api/admin/categories/" + categoryId), adminToken, 409, 40900, "该分类下存在商品，无法删除");

        expectOk(put("/api/admin/categories/" + categoryId), adminToken,
                Map.of("name", categoryName + "-改", "sortOrder", 5), 200);
        JsonNode offShelf = expectOk(patch("/api/admin/products/" + productId + "/status"), adminToken,
                Map.of("status", "OFF_SHELF"), 200).get("data");
        assertThat(offShelf.get("status").asText()).isEqualTo("OFF_SHELF");
        expectError(get("/api/products/" + productId), null, 404, 40400, "商品不存在或已下架");

        JsonNode emptyCategory = expectOk(post("/api/admin/categories"), adminToken,
                Map.of("name", "临时分类-" + UUID.randomUUID().toString().substring(0, 8)), 200).get("data");
        expectOk(delete("/api/admin/categories/" + emptyCategory.get("id").asLong()), adminToken, null, 200);
        expectError(post("/api/admin/products"), adminToken, 404, 40400, "分类不存在",
                productBody(emptyCategory.get("id").asLong(), "无分类商品", "", "", "10.00", 1));

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("flashmall_cache_requests_total")));
    }

    @Test
    void publicCatalogSupportsSortingPriceAndStockFilters() throws Exception {
        String adminToken = adminToken();
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "筛选分类-" + UUID.randomUUID().toString().substring(0, 8), "sortOrder", 1))
                .get("id").asLong();

        publishProduct(adminToken, categoryId, "低价有货", "30.00", 5);
        publishProduct(adminToken, categoryId, "高价缺货", "300.00", 0);
        publishProduct(adminToken, categoryId, "中价有货", "120.00", 3);

        String base = "/api/products?categoryId=" + categoryId + "&size=10";
        JsonNode defaultPage = okData(get(base), null, null);
        assertThat(defaultPage.get("total").asLong()).isEqualTo(3);
        assertThat(productNames(defaultPage)).containsExactly("中价有货", "高价缺货", "低价有货");
        assertThat(defaultPage.get("records").get(0).get("salesCount").asInt()).isZero();

        assertThat(productNames(okData(get(base + "&sort=price_asc"), null, null)))
                .containsExactly("低价有货", "中价有货", "高价缺货");
        assertThat(productNames(okData(get(base + "&sort=price_desc"), null, null)))
                .containsExactly("高价缺货", "中价有货", "低价有货");
        JsonNode newest = okData(get(base + "&sort=newest"), null, null);
        assertThat(newest.get("total").asLong()).isEqualTo(3);
        JsonNode sales = okData(get(base + "&sort=sales_desc"), null, null);
        assertThat(sales.get("total").asLong()).isEqualTo(3);

        JsonNode inStock = okData(get(base + "&inStockOnly=true"), null, null);
        assertThat(inStock.get("total").asLong()).isEqualTo(2);
        assertThat(productNames(inStock)).containsExactly("中价有货", "低价有货");

        JsonNode priceRange = okData(get(base + "&minPrice=50&maxPrice=200"), null, null);
        assertThat(priceRange.get("total").asLong()).isEqualTo(1);
        assertThat(productNames(priceRange)).containsExactly("中价有货");

        JsonNode exactPrice = okData(get(base + "&minPrice=30&maxPrice=30"), null, null);
        assertThat(productNames(exactPrice)).containsExactly("低价有货");

        JsonNode combined = okData(get(base + "&minPrice=20&maxPrice=200&inStockOnly=true&sort=price_desc"),
                null, null);
        assertThat(productNames(combined)).containsExactly("中价有货", "低价有货");

        expectError(get(base + "&sort=hot"), null, 400, 40000, "不支持的排序方式: hot");
        expectError(get(base + "&minPrice=200&maxPrice=100"), null, 400, 40000, "最低价不能高于最高价");
        expectError(get(base + "&minPrice=-1"), null, 400, 40000, "最低价不能小于 0");
    }

    private long publishProduct(String adminToken, long categoryId, String name, String price, int stock)
            throws Exception {
        long productId = okData(post("/api/admin/products"), adminToken,
                productBody(categoryId, name, "筛选测试商品", "", price, stock)).get("id").asLong();
        JsonNode published = okData(patch("/api/admin/products/" + productId + "/status"), adminToken,
                Map.of("status", "ON_SALE"));
        assertThat(published.get("status").asText()).isEqualTo("ON_SALE");
        return productId;
    }

    private List<String> productNames(JsonNode page) {
        List<String> names = new ArrayList<>();
        page.get("records").forEach(record -> names.add(record.get("name").asText()));
        return names;
    }

    private Map<String, Object> productBody(long categoryId, String name, String description, String imageUrl,
                                            String price, int stock) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", description);
        body.put("imageUrl", imageUrl);
        body.put("price", new BigDecimal(price));
        body.put("stock", stock);
        return body;
    }

    private Map<String, Object> productUpdateBody(long categoryId, String name, String description, String imageUrl,
                                                  String price) {
        Map<String, Object> body = productBody(categoryId, name, description, imageUrl, price, 0);
        body.remove("stock");
        return body;
    }
}
