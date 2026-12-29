package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.order.entity.OrderOutbox;
import com.flashmall.order.mapper.OrderOutboxMapper;
import com.flashmall.order.mq.OrderCreatePublisher;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import com.flashmall.order.service.OrderOutboxService;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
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

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration",
        "flashmall.order.outbox-base-backoff-seconds=0",
        "flashmall.order.outbox-max-attempts=2",
        "flashmall.order.outbox-initial-delay-ms=600000"
})
@AutoConfigureMockMvc
@Testcontainers
class OrderOutboxIntegrationTest extends ApiTestSupport {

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

    @MockitoBean
    private OrderCreatePublisher orderCreatePublisher;

    @MockitoBean
    private OrderTimeoutPublisher orderTimeoutPublisher;

    @Autowired
    private OrderOutboxMapper outboxMapper;

    @Autowired
    private OrderOutboxService outboxService;

    @Test
    void failedPublishIsRetriedAndDeadLettersReleaseStock() throws Exception {
        String adminToken = adminToken();
        String sellerToken = loginToken("seller", "seller123");
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        long categoryId = okData(post("/api/admin/categories"), adminToken,
                Map.of("name", "异步消息分类-" + suffix, "sortOrder", 1)).get("id").asLong();
        long productId = createPublishedProduct(sellerToken, categoryId, "异步消息商品-" + suffix,
                "25.00", 5);
        String buyerToken = loginToken(registerUser(), "pass1234");

        doThrow(new IllegalStateException("mq temporarily down")).when(orderCreatePublisher).publish(any());
        JsonNode accepted = okData(post("/api/orders").header("Idempotency-Key", "outbox-" + suffix),
                buyerToken, orderBody(productId, 2));
        String orderNo = accepted.get("orderNo").asText();
        assertThat(accepted.get("status").asText()).isEqualTo("CREATING");

        OrderOutbox pending = outboxMapper.selectByOrderNo(orderNo);
        assertThat(pending).isNotNull();
        assertThat(pending.getStatus()).isEqualTo("PENDING");
        assertThat(pending.getAttempts()).isEqualTo(1);
        assertThat(pending.getLastError()).contains("mq temporarily down");
        assertThat(stockOfProduct(productId)).isEqualTo(3);
        JsonNode stillCreating = okData(get("/api/orders/submissions/" + orderNo), buyerToken, null);
        assertThat(stillCreating.hasNonNull("id")).isFalse();

        doNothing().when(orderCreatePublisher).publish(any());
        assertThat(outboxService.dispatchDue()).isGreaterThanOrEqualTo(1);
        OrderOutbox sent = outboxMapper.selectByOrderNo(orderNo);
        assertThat(sent.getStatus()).isEqualTo("SENT");
        assertThat(sent.getSentAt()).isNotNull();
        assertThat(sent.getAttempts()).isEqualTo(1);

        // 第二次消息一直发送失败：达到最大重试次数后进入 DEAD，并补偿预扣库存、标记受理失败
        String buyer2Token = loginToken(registerUser(), "pass1234");
        doThrow(new IllegalStateException("mq still down")).when(orderCreatePublisher).publish(any());
        JsonNode accepted2 = okData(post("/api/orders").header("Idempotency-Key", "outbox-dead-" + suffix),
                buyer2Token, orderBody(productId, 2));
        String orderNo2 = accepted2.get("orderNo").asText();
        assertThat(stockOfProduct(productId)).isEqualTo(1);
        assertThat(outboxMapper.selectByOrderNo(orderNo2).getAttempts()).isEqualTo(1);
        outboxService.dispatchDue();
        OrderOutbox dead = outboxMapper.selectByOrderNo(orderNo2);
        assertThat(dead.getStatus()).isEqualTo("DEAD");
        assertThat(dead.getAttempts()).isEqualTo(2);
        assertThat(dead.getLastError()).contains("mq still down");
        assertThat(stockOfProduct(productId)).isEqualTo(3);
        expectError(get("/api/orders/submissions/" + orderNo2), buyer2Token,
                409, 40900, "下单服务繁忙，请稍后重新下单");
    }

    private long createPublishedProduct(String sellerToken, long categoryId, String name,
                                        String price, int stock) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", name + " 描述");
        body.put("imageUrl", "https://example.com/" + UUID.randomUUID() + ".jpg");
        body.put("price", new BigDecimal(price));
        body.put("stock", stock);
        long productId = okData(post("/api/seller/products"), sellerToken, body).get("id").asLong();
        okData(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch("/api/seller/products/" + productId + "/status"), sellerToken, Map.of("status", "ON_SALE"));
        return productId;
    }

    private int stockOfProduct(long productId) throws Exception {
        return okData(get("/api/products/" + productId), null, null).get("stock").asInt();
    }

    private Map<String, Object> orderBody(long productId, int quantity) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", java.util.List.of(Map.of("productId", productId, "quantity", quantity)));
        body.put("receiverName", "异步消息买家");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区异步路 22 号");
        return body;
    }
}
