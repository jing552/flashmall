package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.support.ApiTestSupport;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration",
        "flashmall.rate-limit.auth-per-minute=5",
        "flashmall.rate-limit.order-per-minute=2"
})
@AutoConfigureMockMvc
@AutoConfigureObservability
@Testcontainers
class RateLimitIntegrationTest extends ApiTestSupport {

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
    private MeterRegistry meterRegistry;

    @Test
    void authEndpointsAreRateLimitedPerIp() throws Exception {
        String limitedIp = "10.99.0.1";
        Map<String, Object> badLogin = Map.of("username", "nobody", "password", "wrong-pass");
        for (int i = 0; i < 5; i++) {
            expectError(withIp(post("/api/auth/login"), limitedIp), null, 401, 40100,
                    "账号或密码错误，请检查后重试", badLogin);
        }
        expectError(withIp(post("/api/auth/login"), limitedIp), null, 429, 42900,
                "登录/注册请求过于频繁，请稍后重试", badLogin);
        expectError(withIp(post("/api/auth/register"), limitedIp), null, 429, 42900,
                "登录/注册请求过于频繁，请稍后重试",
                Map.of("username", uniqueUsername(), "phone", uniquePhone(), "smsCode", "111111",
                        "password", "pass1234"));
        expectError(withIp(post("/api/auth/login"), "10.99.0.2"), null, 401, 40100,
                "账号或密码错误，请检查后重试", badLogin);
    }

    @Test
    void orderSubmissionIsRateLimitedPerUser() throws Exception {
        String adminToken = adminToken();
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "限流测试-" + UUID.randomUUID().toString().substring(0, 8), "sortOrder", 1))
                .get("id").asLong();
        Map<String, Object> productBody = new LinkedHashMap<>();
        productBody.put("categoryId", categoryId);
        productBody.put("name", "限流商品");
        productBody.put("description", "限流商品描述");
        productBody.put("imageUrl", "https://example.com/limit.jpg");
        productBody.put("price", new BigDecimal("10.00"));
        productBody.put("stock", 10);
        long productId = okData(post("/api/admin/products"), adminToken, productBody).get("id").asLong();
        okData(patch("/api/admin/products/" + productId + "/status"), adminToken, Map.of("status", "ON_SALE"));

        String userToken = loginToken(registerUser(), "pass1234");
        Map<String, Object> orderBody = new LinkedHashMap<>();
        orderBody.put("items", List.of(Map.of("productId", productId, "quantity", 1)));
        orderBody.put("receiverName", "限流测试");
        orderBody.put("receiverPhone", "13800138000");
        orderBody.put("receiverAddress", "上海市浦东新区限流路 1 号");

        JsonNode first = okData(post("/api/orders").header("Idempotency-Key", "rl-" + UUID.randomUUID()),
                userToken, orderBody);
        assertThat(first.get("status").asText()).isEqualTo("CREATING");
        JsonNode second = okData(post("/api/orders").header("Idempotency-Key", "rl-" + UUID.randomUUID()),
                userToken, orderBody);
        assertThat(second.get("orderNo").asText()).isNotEqualTo(first.get("orderNo").asText());
        assertThat(okData(get("/api/products/" + productId), null, null).get("stock").asInt()).isEqualTo(8);

        expectError(post("/api/orders").header("Idempotency-Key", "rl-" + UUID.randomUUID()), userToken,
                429, 42900, "下单请求过于频繁，请稍后重试", orderBody);
        assertThat(okData(get("/api/products/" + productId), null, null).get("stock").asInt()).isEqualTo(8);

        assertThat(meterRegistry.get("flashmall.ratelimit.rejected").tag("bucket", "order").counter().count())
                .isGreaterThanOrEqualTo(1.0);
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("flashmall_stock_reserve_total")))
                .andExpect(content().string(containsString("flashmall_orders_submitted_total")))
                .andExpect(content().string(containsString("flashmall_ratelimit_rejected_total")));
    }

    private MockHttpServletRequestBuilder withIp(MockHttpServletRequestBuilder builder, String ip) {
        return builder.with(request -> {
            request.setRemoteAddr(ip);
            return request;
        });
    }
}
