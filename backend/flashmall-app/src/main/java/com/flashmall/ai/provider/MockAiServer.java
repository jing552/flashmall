package com.flashmall.ai.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deterministic OpenAI-compatible model endpoint for local E2E when provider=mock.
 */
@Component
@ConditionalOnProperty(name = "flashmall.ai.provider", havingValue = "mock")
public class MockAiServer {

    private static final Logger log = LoggerFactory.getLogger(MockAiServer.class);
    private static final Pattern PRODUCT_ID = Pattern.compile("商品\\s*(\\d+)");
    private static final Pattern ADDRESS_ID = Pattern.compile("地址\\s*(\\d+)");
    private static final Pattern SKU_ID = Pattern.compile("规格\\s*(\\d+)");
    private static final Pattern QUANTITY = Pattern.compile("数量\\s*(\\d+)");
    private static final Pattern COUPON_ID = Pattern.compile("优惠券\\s*(\\d+)");
    private static final Pattern ORDER_ID = Pattern.compile("订单\\s*(\\d+)");
    private static final Pattern SUB_ORDER_ID = Pattern.compile("发货单\\s*(\\d+)");

    private final ObjectMapper objectMapper;
    private HttpServer server;
    private int port;

    public MockAiServer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.setExecutor(Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "mock-ai-server");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
            port = server.getAddress().getPort();
            log.info("Mock AI model server started on 127.0.0.1:{}", port);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to start mock AI server", ex);
        }
    }

    @PreDestroy
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            JsonNode request = objectMapper.readTree(exchange.getRequestBody().readAllBytes());
            String lastUser = lastRoleContent(request.path("messages"), "user");
            String lastRole = lastRole(request.path("messages"));
            String toolContent = lastRoleContent(request.path("messages"), "tool");
            boolean stream = request.path("stream").asBoolean(true);

            if (lastUser.contains("触发错误")) {
                byte[] error = "{\"error\":{\"message\":\"mock model unavailable\"}}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(500, error.length);
                exchange.getResponseBody().write(error);
                return;
            }
            if (isSummaryRequest(request.path("messages"))) {
                writeSummary(exchange, stream);
                return;
            }
            if ("tool".equals(lastRole)) {
                String answer = toolAnswer(toolContent);
                if (stream) {
                    writeTextSse(exchange, answer);
                } else {
                    writeTextJson(exchange, answer);
                }
                return;
            }
            if (lastUser.contains("知识库") || lastUser.contains("平台规则")
                    || lastUser.contains("售后规则") || lastUser.contains("退货规则")
                    || lastUser.contains("商品说明")) {
                Map<String, Object> args = new LinkedHashMap<>();
                args.put("query", lastUser);
                if (lastUser.contains("商品说明")) {
                    args.put("docType", "PRODUCT_DESCRIPTION");
                    args.put("productId", extractLong(PRODUCT_ID, lastUser, 1L));
                } else if (lastUser.contains("售后规则") || lastUser.contains("退货规则")) {
                    args.put("docType", "AFTER_SALES_RULE");
                }
                writeToolCall(exchange, stream, "search_knowledge_base",
                        objectMapper.writeValueAsString(args));
            } else if (lastUser.contains("按偏好推荐")) {
                writeToolCall(exchange, stream, "recommend_products", "{\"limit\":2}");
            } else if (lastUser.contains("我的偏好") || lastUser.contains("用户画像")
                    || lastUser.contains("偏好推荐")) {
                writeToolCall(exchange, stream, "get_user_profile", "{}");
            } else if (lastUser.contains("取消订单")) {
                long orderId = extractLong(ORDER_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "cancel_order", "{\"orderId\":" + orderId + "}");
            } else if (lastUser.contains("确认收货")) {
                long orderId = extractLong(ORDER_ID, lastUser, 1L);
                long subOrderId = extractLong(SUB_ORDER_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "confirm_receipt",
                        "{\"orderId\":" + orderId + ",\"subOrderId\":" + subOrderId + "}");
            } else if (lastUser.contains("批量")) {
                long productId = extractLong(PRODUCT_ID, lastUser, 1L);
                writeToolCalls(exchange, stream,
                        "set_favorite", "{\"productId\":" + productId + ",\"favorite\":true}",
                        "checkin_points", "{}");
            } else if (lastUser.contains("签到")) {
                writeToolCall(exchange, stream, "checkin_points", "{}");
            } else if (lastUser.contains("积分")) {
                writeToolCall(exchange, stream, "get_points_overview", "{}");
            } else if (lastUser.contains("下单")) {
                long productId = extractLong(PRODUCT_ID, lastUser, 1L);
                long addressId = extractLong(ADDRESS_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "create_order",
                        "{\"items\":[{\"productId\":" + productId + ",\"quantity\":1}],\"addressId\":" + addressId + "}");
            } else if (lastUser.contains("订单")) {
                writeToolCall(exchange, stream, "list_my_orders", "{}");
            } else if (lastUser.contains("加入购物车") || lastUser.contains("加购")) {
                long productId = extractLong(PRODUCT_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "add_to_cart",
                        "{\"productId\":" + productId + ",\"quantity\":1}");
            } else if (lastUser.contains("领取优惠券")) {
                long couponId = extractLong(COUPON_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "claim_coupon", "{\"couponId\":" + couponId + "}");
            } else if (lastUser.contains("优惠券")) {
                writeToolCall(exchange, stream, "list_my_coupons", "{}");
            } else if (lastUser.contains("取消收藏")) {
                long productId = extractLong(PRODUCT_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "set_favorite",
                        "{\"productId\":" + productId + ",\"favorite\":false}");
            } else if (lastUser.contains("收藏")) {
                long productId = extractLong(PRODUCT_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "set_favorite",
                        "{\"productId\":" + productId + ",\"favorite\":true}");
            } else if (lastUser.contains("修改购物车") || lastUser.contains("购物车数量")) {
                long skuId = extractLong(SKU_ID, lastUser, 1L);
                int quantity = (int) extractLong(QUANTITY, lastUser, 2L);
                writeToolCall(exchange, stream, "update_cart_item",
                        "{\"skuId\":" + skuId + ",\"quantity\":" + quantity + "}");
            } else if (lastUser.contains("移除购物车") || lastUser.contains("删除购物车")) {
                long skuId = extractLong(SKU_ID, lastUser, 1L);
                writeToolCall(exchange, stream, "remove_cart_item", "{\"skuId\":" + skuId + "}");
            } else if (lastUser.contains("售后") || lastUser.contains("退货")) {
                writeToolCall(exchange, stream, "list_my_returns", "{}");
            } else if (lastUser.contains("地址")) {
                writeToolCall(exchange, stream, "list_my_addresses", "{}");
            } else {
                String answer = "你好，我是 FlashMall AI 客服，可以帮你查询商品、订单、售后、积分、优惠券和收货地址，也可以在确认后帮你加入购物车、领券、收藏、签到和下单。";
                if (stream) {
                    writeTextSse(exchange, answer);
                } else {
                    writeTextJson(exchange, answer);
                }
            }
        }
    }

    private static long extractLong(Pattern pattern, String text, long defaultValue) {
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            try {
                return Long.parseLong(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return defaultValue;
    }

    private static boolean isSummaryRequest(JsonNode messages) {
        for (JsonNode message : messages) {
            String role = message.path("role").asText();
            String content = message.path("content").asText("");
            if ("system".equals(role) && content.contains("历史对话压缩")) {
                return true;
            }
        }
        return false;
    }

    private void writeSummary(HttpExchange exchange, boolean stream) throws IOException {
        String summary = "历史对话摘要：用户此前咨询过商品、订单、售后或积分相关信息；后续回答请结合最近对话继续。";
        if (stream) {
            writeTextSse(exchange, summary);
        } else {
            writeTextJson(exchange, summary);
        }
    }

    private static String lastRoleContent(JsonNode messages, String role) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            JsonNode message = messages.get(i);
            if (role.equals(message.path("role").asText())) {
                JsonNode content = message.path("content");
                return content.isTextual() ? content.asText() : content.toString();
            }
        }
        return "";
    }

    private static String lastRole(JsonNode messages) {
        if (messages.isEmpty()) {
            return "";
        }
        return messages.get(messages.size() - 1).path("role").asText();
    }

    private static String toolAnswer(String toolContent) {
        log.info("Mock AI received tool result: {}", toolContent);
        String normalizedToolContent = toolContent.replace("\\\"", "\"");
        if (normalizedToolContent.contains("\"preferredCategories\"")
                && !normalizedToolContent.contains("\"recommendReason\"")) {
            return "已读取**你的偏好画像**，我会按你的偏好为你提供建议。";
        }
        if (normalizedToolContent.contains("\"recommendReason\"")) {
            return "已按你的偏好为你推荐商品，请查看下方商品链接。";
        }
        if (toolContent.contains("已取消，库存")) {
            return "订单已取消，库存与优惠券已释放。";
        }
        if (toolContent.contains("已确认收货")) {
            return "已确认收货，订单状态已更新。";
        }
        if (normalizedToolContent.contains("\"results\"")) {
            if (normalizedToolContent.contains("\"total\":0")) {
                return "未查询到相关知识库资料，请补充关键词或前往对应页面查看。";
            }
            return "已为你查询到知识库资料，请查看相关说明和来源链接。";
        }
        if (toolContent.contains("已加入购物车")) {
            return "已为你加入购物车。";
        }
        if (toolContent.contains("订单已创建")) {
            return "订单已创建，请在订单页手动完成支付。";
        }
        if (toolContent.contains("签到成功")) {
            return "签到成功，积分已到账。";
        }
        if (toolContent.contains("已取消收藏")) {
            return "已取消收藏该商品。";
        }
        if (toolContent.contains("已收藏")) {
            return "已收藏该商品。";
        }
        if (toolContent.contains("领取成功")) {
            return "优惠券已领取，可在我的优惠券中查看。";
        }
        if (toolContent.contains("数量已更新")) {
            return "购物车商品数量已更新。";
        }
        if (toolContent.contains("已从购物车移除")) {
            return "已从购物车移除该商品。";
        }
        if (toolContent.contains("取消") || toolContent.contains("DENIED")) {
            return "好的，已取消本次操作。";
        }
        return "已为你查询到相关信息，详情请查看下方链接。";
    }

    private void writeTextJson(HttpExchange exchange, String text) throws IOException {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("id", "chatcmpl-mock");
        root.put("object", "chat.completion");
        root.put("created", System.currentTimeMillis() / 1000);
        root.put("model", "mock-deepseek");
        ArrayNode choices = root.putArray("choices");
        ObjectNode choice = choices.addObject();
        choice.put("index", 0);
        ObjectNode message = choice.putObject("message");
        message.put("role", "assistant");
        message.put("content", text);
        choice.put("finish_reason", "stop");
        byte[] body = objectMapper.writeValueAsBytes(root);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
    }

    private void writeTextSse(HttpExchange exchange, String text) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().add("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0);
        var out = exchange.getResponseBody();
        int middle = Math.max(1, text.length() / 2);
        writeChunk(out, textDelta(text.substring(0, middle)), null);
        writeChunk(out, textDelta(text.substring(middle)), "stop");
        writeDone(out);
        out.flush();
    }

    private void writeToolCall(HttpExchange exchange, boolean stream, String name, String arguments)
            throws IOException {
        writeToolCalls(exchange, stream, name, arguments);
    }

    private void writeToolCalls(HttpExchange exchange, boolean stream, String... nameAndArgs)
            throws IOException {
        if (!stream) {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("id", "chatcmpl-mock");
            root.put("object", "chat.completion");
            root.put("created", System.currentTimeMillis() / 1000);
            root.put("model", "mock-deepseek");
            ArrayNode choices = root.putArray("choices");
            ObjectNode choice = choices.addObject();
            choice.put("index", 0);
            ObjectNode message = choice.putObject("message");
            message.put("role", "assistant");
            ArrayNode toolCalls = message.putArray("tool_calls");
            for (int i = 0; i + 1 < nameAndArgs.length; i += 2) {
                ObjectNode call = toolCalls.addObject();
                call.put("id", "call_mock_" + System.nanoTime() + "_" + i);
                call.put("type", "function");
                call.set("function", objectMapper.createObjectNode()
                        .put("name", nameAndArgs[i]).put("arguments", nameAndArgs[i + 1]));
            }
            choice.put("finish_reason", "tool_calls");
            byte[] body = objectMapper.writeValueAsBytes(root);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            return;
        }
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().add("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0);
        var out = exchange.getResponseBody();
        ObjectNode delta = objectMapper.createObjectNode();
        delta.put("role", "assistant");
        ArrayNode toolCalls = delta.putArray("tool_calls");
        for (int i = 0; i + 1 < nameAndArgs.length; i += 2) {
            ObjectNode call = toolCalls.addObject();
            call.put("index", i / 2);
            call.put("id", "call_mock_" + System.nanoTime() + "_" + i);
            call.put("type", "function");
            ObjectNode function = call.putObject("function");
            function.put("name", nameAndArgs[i]);
            function.put("arguments", nameAndArgs[i + 1]);
        }
        writeChunk(out, delta, "tool_calls");
        writeDone(out);
        out.flush();
    }

    private ObjectNode textDelta(String text) {
        ObjectNode delta = objectMapper.createObjectNode();
        delta.put("role", "assistant");
        delta.put("content", text);
        return delta;
    }

    private void writeChunk(java.io.OutputStream out, ObjectNode delta, String finishReason) throws IOException {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("id", "chatcmpl-mock");
        root.put("object", "chat.completion.chunk");
        root.put("created", System.currentTimeMillis() / 1000);
        root.put("model", "mock-deepseek");
        ArrayNode choices = root.putArray("choices");
        ObjectNode choice = choices.addObject();
        choice.put("index", 0);
        choice.set("delta", delta);
        if (finishReason == null) {
            choice.putNull("finish_reason");
        } else {
            choice.put("finish_reason", finishReason);
        }
        out.write(("data: " + objectMapper.writeValueAsString(root) + "\n\n")
                .getBytes(StandardCharsets.UTF_8));
    }

    private void writeDone(java.io.OutputStream out) throws IOException {
        out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
    }
}
