package com.flashmall.aipoc;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.Model;
import io.agentscope.core.state.AgentStateStore;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class AgentscopePocIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final List<JsonNode> MODEL_REQUESTS = new CopyOnWriteArrayList<>();
    private static final List<String> MODEL_PATHS = new CopyOnWriteArrayList<>();
    private static HttpServer fakeModelServer;

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("flashmall")
            .withUsername("flashmall")
            .withPassword("flashmall");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("poc.deepseek.base-url", () -> "http://127.0.0.1:" + startFakeServer());
        registry.add("poc.deepseek.api-key", () -> "poc-test-key");
        registry.add("poc.deepseek.model", () -> "deepseek-chat");
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    AgentStateStore stateStore;

    @Autowired
    PocTools pocTools;

    @Autowired
    PocAgentService pocAgentService;

    @Autowired
    PocAgentConfig pocAgentConfig;

    @Autowired
    Model deepSeekPocModel;

    @AfterAll
    static void stopFakeServer() {
        if (fakeModelServer != null) {
            fakeModelServer.stop(0);
            fakeModelServer = null;
        }
    }

    @Test
    void readToolRunsDirectlyAndSessionStatePersistsInMysql() throws Exception {
        String sse = postSse("/api/ai/poc/chat", Map.of(
                "userId", "u1",
                "sessionId", "s1",
                "message", "查询我的积分"));
        assertThat(sse).contains("event:TOOL_CALL_START").contains("query_points");
        assertThat(sse).contains("1280");
        assertThat(sse).contains("event:TEXT_BLOCK_DELTA");
        assertThat(sse).contains("event:AGENT_END");

        assertThat(stateStore.exists("u1", "s1")).isTrue();
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM agentscope_poc_sessions WHERE session_id = ?",
                Integer.class, "u1:s1");
        assertThat(rows).isNotNull().isGreaterThan(0);
        assertThat(pocTools.addedCartActions()).noneMatch(action -> action.startsWith("u1:"));

        // A brand-new agent instance using the same MySQL state store must reload prior messages.
        ReActAgent rebuiltAgent = pocAgentConfig.pocAgent(deepSeekPocModel, pocTools, stateStore);
        rebuiltAgent.call(
                List.of(new UserMessage("你好")),
                RuntimeContext.builder()
                        .userId("u1")
                        .sessionId("s1")
                        .put(UserContext.class, new UserContext("u1"))
                        .build()).block();
        JsonNode lastRequest = MODEL_REQUESTS.get(MODEL_REQUESTS.size() - 1);
        assertThat(lastRequest.toString()).contains("查询我的积分");
        assertThat(MODEL_PATHS).anyMatch(path -> path.endsWith("/chat/completions"));
    }

    @Test
    void writeToolRequiresUserConfirmationAndSupportsApproveAndDeny() throws Exception {
        String askWithApprove = postSse("/api/ai/poc/chat", Map.of(
                "userId", "u2",
                "sessionId", "s2",
                "message", "帮我把机械键盘加入购物车"));
        assertThat(askWithApprove)
                .contains("event:REQUIRE_USER_CONFIRM")
                .contains("add_to_cart")
                .contains("机械键盘");
        assertThat(pocTools.addedCartActions()).noneMatch(action -> action.startsWith("u2:"));

        String approved = postSse("/api/ai/poc/confirm", Map.of(
                "userId", "u2",
                "sessionId", "s2",
                "approved", true));
        assertThat(approved).contains("已为您加入购物车");
        assertThat(pocTools.addedCartActions()).contains("u2:机械键盘x1");

        String askWithDeny = postSse("/api/ai/poc/chat", Map.of(
                "userId", "u3",
                "sessionId", "s3",
                "message", "帮我把机械键盘加入购物车"));
        assertThat(askWithDeny).contains("event:REQUIRE_USER_CONFIRM");
        String denied = postSse("/api/ai/poc/confirm", Map.of(
                "userId", "u3",
                "sessionId", "s3",
                "approved", false));
        assertThat(denied).contains("已取消本次操作");
        assertThat(pocTools.addedCartActions()).noneMatch(action -> action.startsWith("u3:"));
    }

    @Test
    void modelFailureReturnsGenericFallbackWithoutRawError() throws Exception {
        String fallback = postSse("/api/ai/poc/chat", Map.of(
                "userId", "u4",
                "sessionId", "s4",
                "message", "触发错误"));
        assertThat(fallback).contains("event:FALLBACK");
        assertThat(fallback).contains("AI 客服暂时无法处理，请稍后再试");
        assertThat(fallback).doesNotContain("500").doesNotContain("Failed to call OpenAI");
    }

    private String postSse(String path, Map<String, Object> body) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(45))
                .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    private static synchronized int startFakeServer() {
        if (fakeModelServer != null) {
            return fakeModelServer.getAddress().getPort();
        }
        try {
            fakeModelServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            fakeModelServer.createContext("/", AgentscopePocIntegrationTest::handleModelRequest);
            fakeModelServer.setExecutor(Executors.newCachedThreadPool());
            fakeModelServer.start();
            return fakeModelServer.getAddress().getPort();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to start fake OpenAI-compatible server", ex);
        }
    }

    private static void handleModelRequest(HttpExchange exchange) throws IOException {
        try (exchange) {
            byte[] requestBytes = exchange.getRequestBody().readAllBytes();
            JsonNode request = MAPPER.readTree(requestBytes);
            MODEL_PATHS.add(exchange.getRequestURI().getPath());
            MODEL_REQUESTS.add(request);

            String lastUserText = lastUserText(request.path("messages"));
            String lastRole = lastMessageRole(request.path("messages"));
            if (lastUserText.contains("触发错误")) {
                byte[] errorBody = "{\"error\":{\"message\":\"upstream model unavailable\"}}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(500, errorBody.length);
                exchange.getResponseBody().write(errorBody);
                return;
            }

            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.getResponseHeaders().add("Cache-Control", "no-cache");
            exchange.sendResponseHeaders(200, 0);
            var out = exchange.getResponseBody();

            if ("tool".equals(lastRole)) {
                String toolContent = lastToolContent(request.path("messages"));
                String answer = toolAnswer(toolContent);
                writeTextChunks(out, answer);
            } else if (lastUserText.contains("积分")) {
                writeToolCall(out, "query_points", "{}");
            } else if (lastUserText.contains("加入购物车")) {
                writeToolCall(out, "add_to_cart",
                        "{\"productName\":\"机械键盘\",\"quantity\":1}");
            } else {
                writeTextChunks(out, "你好，我是 FlashMall AI 客服 PoC。");
            }
            out.flush();
        }
    }

    private static String lastUserText(JsonNode messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            JsonNode message = messages.get(i);
            if ("user".equals(message.path("role").asText())) {
                JsonNode content = message.path("content");
                return content.isTextual() ? content.asText() : content.toString();
            }
        }
        return "";
    }

    private static String lastMessageRole(JsonNode messages) {
        if (messages.isEmpty()) {
            return "";
        }
        return messages.get(messages.size() - 1).path("role").asText();
    }

    private static String lastToolContent(JsonNode messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            JsonNode message = messages.get(i);
            if ("tool".equals(message.path("role").asText())) {
                JsonNode content = message.path("content");
                return content.isTextual() ? content.asText() : content.toString();
            }
        }
        return "";
    }

    private static String toolAnswer(String toolContent) {
        if (toolContent.contains("1280")) {
            return "您的积分余额是 1280 分。";
        }
        if (toolContent.contains("已加入购物车")) {
            return "已为您加入购物车。";
        }
        if (toolContent.contains("取消") || toolContent.contains("denied")
                || toolContent.contains("拒绝") || toolContent.contains("DENIED")) {
            return "好的，已取消本次操作。";
        }
        return "工具已执行完成。";
    }

    private static void writeTextChunks(java.io.OutputStream out, String text) throws IOException {
        int middle = Math.max(1, text.length() / 2);
        writeChunk(out, textDelta(text.substring(0, middle)), null);
        writeChunk(out, textDelta(text.substring(middle)), "stop");
        writeDone(out);
    }

    private static void writeToolCall(java.io.OutputStream out, String toolName, String arguments)
            throws IOException {
        ObjectNode delta = MAPPER.createObjectNode();
        delta.put("role", "assistant");
        ArrayNode toolCalls = delta.putArray("tool_calls");
        ObjectNode call = toolCalls.addObject();
        call.put("index", 0);
        call.put("id", "call_poc_" + System.nanoTime());
        call.put("type", "function");
        ObjectNode function = call.putObject("function");
        function.put("name", toolName);
        function.put("arguments", arguments);
        writeChunk(out, delta, "tool_calls");
        writeDone(out);
    }

    private static ObjectNode textDelta(String text) {
        ObjectNode delta = MAPPER.createObjectNode();
        delta.put("role", "assistant");
        delta.put("content", text);
        return delta;
    }

    private static void writeChunk(java.io.OutputStream out, ObjectNode delta, String finishReason)
            throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("id", "chatcmpl-poc");
        root.put("object", "chat.completion.chunk");
        root.put("created", System.currentTimeMillis() / 1000);
        root.put("model", "deepseek-chat");
        ArrayNode choices = root.putArray("choices");
        ObjectNode choice = choices.addObject();
        choice.put("index", 0);
        choice.set("delta", delta);
        if (finishReason == null) {
            choice.putNull("finish_reason");
        } else {
            choice.put("finish_reason", finishReason);
        }
        out.write(("data: " + MAPPER.writeValueAsString(root) + "\n\n")
                .getBytes(StandardCharsets.UTF_8));
    }

    private static void writeDone(java.io.OutputStream out) throws IOException {
        out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
    }
}
