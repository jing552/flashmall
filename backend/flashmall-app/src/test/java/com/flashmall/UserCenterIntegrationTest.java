package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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
class UserCenterIntegrationTest extends ApiTestSupport {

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

    @Test
    void profileAndPasswordFlowWorks() throws Exception {
        expectError(get("/api/user/profile"), null, 401, 40100, "未登录或登录已过期");
        expectError(get("/api/user/addresses"), null, 401, 40100, "未登录或登录已过期");
        expectError(get("/api/favorites"), null, 401, 40100, "未登录或登录已过期");

        String username = registerUser();
        JsonNode loginData = login(username, "pass1234");
        String token = loginData.get("accessToken").asText();

        JsonNode profile = okData(get("/api/user/profile"), token, null);
        assertThat(profile.get("username").asText()).isEqualTo(username);
        assertThat(profile.get("nickname").asText()).isEqualTo(username);
        assertThat(profile.get("role").asText()).isEqualTo("USER");
        assertThat(profile.get("createdAt").isNull()).isFalse();

        expectError(put("/api/user/profile"), token, 400, 40000, "昵称不能为空", Map.of("nickname", "   "));
        expectError(put("/api/user/profile"), token, 400, 40000, "昵称不能超过 50 个字符",
                Map.of("nickname", "a".repeat(51)));

        JsonNode updated = okData(put("/api/user/profile"), token, Map.of("nickname", "  新昵称  "));
        assertThat(updated.get("nickname").asText()).isEqualTo("新昵称");
        assertThat(okData(get("/api/auth/me"), token, null).get("nickname").asText()).isEqualTo("新昵称");

        expectError(put("/api/user/password"), token, 400, 40000, "原密码不正确",
                Map.of("oldPassword", "wrong123", "newPassword", "newpass123"));
        expectError(put("/api/user/password"), token, 400, 40000, "新密码不能与原密码相同",
                Map.of("oldPassword", "pass1234", "newPassword", "pass1234"));
        expectError(put("/api/user/password"), token, 400, 40000, "新密码长度需为 6-64 个字符",
                Map.of("oldPassword", "pass1234", "newPassword", "123"));
        expectOk(put("/api/user/password"), token,
                Map.of("oldPassword", "pass1234", "newPassword", "newpass123"), 200);

        expectError(post("/api/auth/login"), null, 401, 40100, "账号或密码错误，请检查后重试",
                Map.of("username", username, "password", "pass1234"));
        String newToken = loginToken(username, "newpass123");
        assertThat(okData(get("/api/user/profile"), newToken, null).get("nickname").asText())
                .isEqualTo("新昵称");
    }

    @Test
    void addressBookFlowWorks() throws Exception {
        String userToken = loginToken(registerUser(), "pass1234");
        String otherToken = loginToken(registerUser(), "pass1234");
        assertThat(okData(get("/api/user/addresses"), userToken, null)).isEmpty();

        JsonNode first = okData(post("/api/user/addresses"), userToken,
                addressBody("张三", "13800138000", "上海市浦东新区测试路 1 号", "家", null));
        assertThat(first.get("tag").asText()).isEqualTo("家");
        assertThat(first.get("isDefault").asBoolean()).isTrue();
        long firstId = first.get("id").asLong();

        JsonNode second = okData(post("/api/user/addresses"), userToken,
                addressBody("李四", "13900139000", "北京市朝阳区测试路 2 号", "公司", true));
        assertThat(second.get("isDefault").asBoolean()).isTrue();
        long secondId = second.get("id").asLong();

        JsonNode third = okData(post("/api/user/addresses"), userToken,
                addressBody("王五", "13700137000", "广州市天河区测试路 3 号", "", false));
        assertThat(third.get("isDefault").asBoolean()).isFalse();
        long thirdId = third.get("id").asLong();

        JsonNode list = okData(get("/api/user/addresses"), userToken, null);
        assertThat(list).hasSize(3);
        assertThat(list.get(0).get("id").asLong()).isEqualTo(secondId);
        assertThat(list.get(0).get("isDefault").asBoolean()).isTrue();
        assertThat(list.get(1).get("isDefault").asBoolean()).isFalse();
        assertThat(list.get(2).get("isDefault").asBoolean()).isFalse();

        JsonNode updatedThird = okData(put("/api/user/addresses/" + thirdId), userToken,
                addressBody("王五改", "13700137001", "广州市天河区测试路 33 号", "学校", true));
        assertThat(updatedThird.get("receiverName").asText()).isEqualTo("王五改");
        assertThat(updatedThird.get("tag").asText()).isEqualTo("学校");
        assertThat(updatedThird.get("isDefault").asBoolean()).isTrue();
        assertThat(okData(get("/api/user/addresses"), userToken, null).get(1).get("isDefault").asBoolean())
                .isFalse();

        JsonNode defaultFirst = okData(put("/api/user/addresses/" + firstId + "/default"), userToken, null);
        assertThat(defaultFirst.get("isDefault").asBoolean()).isTrue();
        list = okData(get("/api/user/addresses"), userToken, null);
        assertThat(list.get(0).get("id").asLong()).isEqualTo(firstId);
        assertThat(list.get(0).get("isDefault").asBoolean()).isTrue();
        assertThat(list.get(1).get("isDefault").asBoolean()).isFalse();
        assertThat(list.get(2).get("isDefault").asBoolean()).isFalse();

        expectError(post("/api/user/addresses"), userToken, 400, 40000, "收货电话格式不正确",
                addressBody("测试", "abc", "上海市测试路", "", false));
        expectError(post("/api/user/addresses"), userToken, 400, 40000, "收货人不能为空",
                addressBody("   ", "13800138000", "上海市测试路", "", false));
        expectError(post("/api/user/addresses"), userToken, 400, 40000, "地址标签不能超过 20 个字符",
                addressBody("测试", "13800138000", "上海市测试路", "a".repeat(21), false));
        expectError(post("/api/user/addresses"), userToken, 400, 40000, "收货地址不能超过 255 个字符",
                addressBody("测试", "13800138000", "a".repeat(256), "", false));

        expectError(put("/api/user/addresses/" + firstId), otherToken, 404, 40400, "收货地址不存在",
                addressBody("越权", "13800138000", "上海市测试路", "", false));
        expectError(delete("/api/user/addresses/" + firstId), otherToken, 404, 40400, "收货地址不存在");
        expectError(put("/api/user/addresses/" + firstId + "/default"), otherToken, 404, 40400, "收货地址不存在");

        for (int i = 0; i < 17; i++) {
            okData(post("/api/user/addresses"), userToken,
                    addressBody("批量" + i, "13800138000", "上海市批量路 " + i + " 号", "", false));
        }
        assertThat(okData(get("/api/user/addresses"), userToken, null)).hasSize(20);
        expectError(post("/api/user/addresses"), userToken, 400, 40000, "收货地址最多保存 20 个",
                addressBody("超出", "13800138000", "上海市超出路 1 号", "", false));

        expectOk(delete("/api/user/addresses/" + secondId), userToken, null, 200);
        assertThat(okData(get("/api/user/addresses"), userToken, null)).hasSize(19);
        expectError(delete("/api/user/addresses/" + secondId), userToken, 404, 40400, "收货地址不存在");
    }

    @Test
    void favoritesFlowWorks() throws Exception {
        String adminToken = adminToken();
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "收藏测试-" + UUID.randomUUID().toString().substring(0, 8), "sortOrder", 1))
                .get("id").asLong();
        long onSaleProductId = createProduct(adminToken, categoryId, "收藏商品", "66.00", 5, true);
        long offShelfProductId = createProduct(adminToken, categoryId, "下架商品", "10.00", 5, false);

        String userToken = loginToken(registerUser(), "pass1234");
        String otherToken = loginToken(registerUser(), "pass1234");

        JsonNode status = okData(get("/api/favorites/" + onSaleProductId + "/status"), userToken, null);
        assertThat(status.get("productId").asLong()).isEqualTo(onSaleProductId);
        assertThat(status.get("favorited").asBoolean()).isFalse();
        assertThat(okData(get("/api/favorites?page=1&size=10"), userToken, null).get("total").asLong()).isZero();

        JsonNode added = okData(post("/api/favorites/" + onSaleProductId), userToken, null);
        assertThat(added.get("productId").asLong()).isEqualTo(onSaleProductId);
        assertThat(added.get("favorited").asBoolean()).isTrue();
        JsonNode addedAgain = okData(post("/api/favorites/" + onSaleProductId), userToken, null);
        assertThat(addedAgain.get("favorited").asBoolean()).isTrue();
        assertThat(okData(get("/api/favorites/" + onSaleProductId + "/status"), userToken, null)
                .get("favorited").asBoolean()).isTrue();

        JsonNode page = okData(get("/api/favorites?page=1&size=10"), userToken, null);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode record = page.get("records").get(0);
        assertThat(record.get("productId").asLong()).isEqualTo(onSaleProductId);
        assertThat(record.get("name").asText()).startsWith("收藏商品-");
        assertThat(record.get("categoryName").asText()).startsWith("收藏测试-");
        assertThat(record.get("price").decimalValue()).isEqualByComparingTo("66.00");
        assertThat(record.get("stock").asInt()).isEqualTo(5);
        assertThat(record.get("salesCount").asInt()).isGreaterThanOrEqualTo(0);
        assertThat(record.get("onSale").asBoolean()).isTrue();
        assertThat(record.hasNonNull("createdAt")).isTrue();

        assertThat(okData(get("/api/favorites?page=1&size=10"), otherToken, null).get("total").asLong()).isZero();
        assertThat(okData(get("/api/favorites/" + onSaleProductId + "/status"), otherToken, null)
                .get("favorited").asBoolean()).isFalse();
        assertThat(okData(delete("/api/favorites/" + onSaleProductId), otherToken, null)
                .get("favorited").asBoolean()).isFalse();
        assertThat(okData(get("/api/favorites?page=1&size=10"), userToken, null).get("total").asLong()).isEqualTo(1);

        expectError(post("/api/favorites/" + offShelfProductId), userToken, 404, 40400, "商品不存在或已下架");
        expectError(post("/api/favorites/99999999"), userToken, 404, 40400, "商品不存在或已下架");
        expectError(get("/api/favorites/99999999/status"), userToken, 404, 40400, "商品不存在");
        expectError(get("/api/favorites?page=0"), userToken, 400, 40000, "页码不能小于 1");
        expectError(get("/api/favorites?page=1&size=101"), userToken, 400, 40000, "每页数量不能超过 100");

        JsonNode removed = okData(delete("/api/favorites/" + onSaleProductId), userToken, null);
        assertThat(removed.get("favorited").asBoolean()).isFalse();
        assertThat(okData(delete("/api/favorites/" + onSaleProductId), userToken, null)
                .get("favorited").asBoolean()).isFalse();
        assertThat(okData(get("/api/favorites?page=1&size=10"), userToken, null).get("total").asLong()).isZero();
    }

    private Map<String, Object> addressBody(String name, String phone, String address, String tag, Boolean isDefault) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("receiverName", name);
        body.put("receiverPhone", phone);
        body.put("receiverAddress", address);
        body.put("tag", tag);
        if (isDefault != null) {
            body.put("isDefault", isDefault);
        }
        return body;
    }

    private long createProduct(String adminToken, long categoryId, String name, String price, int stock, boolean onSale)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name + "-" + UUID.randomUUID().toString().substring(0, 6));
        body.put("description", name + " 描述");
        body.put("imageUrl", "");
        body.put("price", new BigDecimal(price));
        body.put("stock", stock);
        long productId = okData(post("/api/admin/products"), adminToken, body).get("id").asLong();
        if (onSale) {
            okData(patch("/api/admin/products/" + productId + "/status"), adminToken, Map.of("status", "ON_SALE"));
        }
        return productId;
    }
}
