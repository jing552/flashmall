package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.order.mq.OrderTimeoutPublisher;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "flashmall.ai.context-window-tokens=240",
        "flashmall.ai.compact-min-turns=2",
        "flashmall.ai.compact-trigger-ratio=0.5",
        "flashmall.ai.compact-target-ratio=0.3",
        "flashmall.ai.keep-recent-turns=1",
        "flashmall.ai.summary-max-tokens=120"
})
@ActiveProfiles("e2e")
@Testcontainers
class AiCompactionIntegrationTest {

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

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Test
    void summaryIsGeneratedWhenContextExceedsThresholdAndFullHistoryIsKept() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String username = "ai_compact_" + suffix;
        String phone = "136" + String.format("%08d", Math.abs(suffix.hashCode()) % 100_000_000);
        call("POST", "/api/auth/sms-code", null, Map.of("phone", phone), 200);
        call("POST", "/api/auth/register", null, Map.of(
                "username", username, "phone", phone, "smsCode", "111111",
                "password", "pass1234", "nickname", "AI压缩测试"), 200);
        String token = data(call("POST", "/api/auth/login", null,
                Map.of("username", username, "password", "pass1234"), 200)).get("accessToken").asText();

        String firstMessage = "第一轮历史内容".repeat(30);
        String firstChat = chat(token, null, firstMessage);
        String conversationNo = extractFirst(firstChat, "\"conversationNo\":\"([^\"]+)\"");
        String secondMessage = "第二轮近期内容".repeat(30);
        String secondChat = chat(token, conversationNo, secondMessage);
        assertThat(secondChat).contains("event:message_end");

        Long conversationId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_conversations WHERE conversation_no = ?", Long.class, conversationNo);
        String summary = jdbcTemplate.queryForObject(
                "SELECT context_summary FROM ai_conversations WHERE id = ?", String.class, conversationId);
        assertThat(summary).isNotBlank().contains("历史对话摘要");

        Long summaryCalls = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_model_calls WHERE conversation_id = ? "
                        + "AND call_type = 'SUMMARY' AND status = 'SUCCESS'",
                Long.class, conversationId);
        assertThat(summaryCalls).isGreaterThanOrEqualTo(1);

        String agentState = jdbcTemplate.queryForObject(
                "SELECT GROUP_CONCAT(state_data SEPARATOR '') FROM agentscope_sessions WHERE session_id LIKE ?",
                String.class, "%:" + conversationNo);
        assertThat(agentState).contains("历史对话摘要");

        java.util.List<String> userHistory = jdbcTemplate.queryForList(
                "SELECT content FROM ai_messages WHERE conversation_id = ? AND role = 'USER' ORDER BY id",
                String.class, conversationId);
        assertThat(userHistory).hasSize(2);
        assertThat(userHistory.get(0)).isEqualTo(firstMessage);
        assertThat(userHistory.get(1)).isEqualTo(secondMessage);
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
