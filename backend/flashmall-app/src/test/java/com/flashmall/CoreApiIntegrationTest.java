package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration")
@AutoConfigureMockMvc
@Testcontainers
class CoreApiIntegrationTest {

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
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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
        JsonNode registered = expectOk(post("/api/auth/register"), null, Map.of(
                "username", username,
                "password", "pass1234",
                "nickname", "测试用户"), 200).get("data");
        assertThat(registered.get("username").asText()).isEqualTo(username);
        assertThat(registered.get("nickname").asText()).isEqualTo("测试用户");
        assertThat(registered.get("role").asText()).isEqualTo("USER");
        assertThat(registered.has("passwordHash")).isFalse();

        expectError(post("/api/auth/register"), null, 409, 40900, "用户名已被注册",
                Map.of("username", username, "password", "pass1234"));
        expectError(post("/api/auth/register"), null, 400, 40000, "用户名长度需为 3-30 个字符",
                Map.of("username", "ab", "password", "pass1234"));
        expectError(post("/api/auth/register"), null, 400, 40000, "密码长度需为 6-64 个字符",
                Map.of("username", uniqueUsername(), "password", "123"));
        expectError(post("/api/auth/login"), null, 401, 40100, "用户名或密码错误",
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

        JsonNode inventory = expectOk(get("/api/admin/products/" + productId + "/inventory"), adminToken, null, 200)
                .get("data");
        assertThat(inventory.get("stock").asInt()).isEqualTo(50);
        JsonNode updatedInventory = expectOk(put("/api/admin/products/" + productId + "/inventory"), adminToken,
                Map.of("stock", 35), 200).get("data");
        assertThat(updatedInventory.get("stock").asInt()).isEqualTo(35);

        JsonNode updated = expectOk(put("/api/admin/products/" + productId), adminToken,
                productUpdateBody(categoryId, "机械键盘 Pro", "87 键热插拔", "https://example.com/keyboard-pro.jpg",
                        "229.00"), 200).get("data");
        assertThat(updated.get("name").asText()).isEqualTo("机械键盘 Pro");
        assertThat(updated.get("price").decimalValue()).isEqualByComparingTo("229.00");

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
    }

    private String registerUser() throws Exception {
        String username = uniqueUsername();
        expectOk(post("/api/auth/register"), null,
                Map.of("username", username, "password", "pass1234"), 200);
        return username;
    }

    private JsonNode login(String username, String password) throws Exception {
        return expectOk(post("/api/auth/login"), null,
                Map.of("username", username, "password", password), 200).get("data");
    }

    private String uniqueUsername() {
        return "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private Map<String, Object> productBody(long categoryId, String name, String description, String imageUrl,
                                            String price, int stock) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", description);
        body.put("imageUrl", imageUrl);
        body.put("price", new java.math.BigDecimal(price));
        body.put("stock", stock);
        return body;
    }

    private Map<String, Object> productUpdateBody(long categoryId, String name, String description, String imageUrl,
                                                  String price) {
        Map<String, Object> body = productBody(categoryId, name, description, imageUrl, price, 0);
        body.remove("stock");
        return body;
    }

    private JsonNode expectOk(MockHttpServletRequestBuilder request, String token, Object body, int expectedStatus)
            throws Exception {
        JsonNode response = perform(request, token, body, expectedStatus);
        assertThat(response.get("code").asInt()).isZero();
        assertThat(response.get("message").asText()).isEqualTo("OK");
        return response;
    }

    private void expectError(MockHttpServletRequestBuilder request, String token, int expectedStatus,
                             int expectedCode, String expectedMessage) throws Exception {
        expectError(request, token, expectedStatus, expectedCode, expectedMessage, null);
    }

    private void expectError(MockHttpServletRequestBuilder request, String token, int expectedStatus,
                             int expectedCode, String expectedMessage, Object body) throws Exception {
        JsonNode response = perform(request, token, body, expectedStatus);
        assertThat(response.get("code").asInt()).isEqualTo(expectedCode);
        assertThat(response.get("message").asText()).isEqualTo(expectedMessage);
        assertThat(response.has("data")).isFalse();
    }

    private JsonNode perform(MockHttpServletRequestBuilder request, String token, Object body, int expectedStatus)
            throws Exception {
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(body));
        }
        String content = mockMvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.code").isNumber())
                .andExpect(jsonPath("$.message").isString())
                .andReturn()
                .getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return objectMapper.readTree(content);
    }
}
