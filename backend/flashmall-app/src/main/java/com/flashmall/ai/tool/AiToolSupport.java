package com.flashmall.ai.tool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.ai.observability.AiTracing;
import com.flashmall.ai.service.AiActionService;
import com.flashmall.ai.store.AiStore;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
public class AiToolSupport {

    private final AiStore store;
    private final ObjectMapper objectMapper;
    private final AiActionService actionService;
    private final AiTracing tracing;
    private final MeterRegistry meterRegistry;

    public AiToolSupport(AiStore store, ObjectMapper objectMapper, AiActionService actionService,
                         AiTracing tracing, MeterRegistry meterRegistry) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.actionService = actionService;
        this.tracing = tracing;
        this.meterRegistry = meterRegistry;
    }

    public String read(AiTurnContext ctx, String toolName, Supplier<Object> supplier) {
        requireContext(ctx);
        long start = System.nanoTime();
        Span span = tracing.startSpan(ctx.trace(), "ai.tool." + toolName);
        span.setAttribute("ai.tool.name", toolName);
        span.setAttribute("ai.tool.type", "READ");
        try {
            Object result = supplier.get();
            String json = objectMapper.writeValueAsString(result);
            int elapsedMs = elapsedMs(start);
            store.insertToolCall(ctx.conversationId(), null, ctx.userId(), "", toolName, "READ",
                    "", "SUCCESS", elapsedMs, ctx.traceId());
            meterRegistry.counter("flashmall.ai.tool.calls", "tool", toolName, "type", "READ",
                    "result", "success").increment();
            meterRegistry.timer("flashmall.ai.tool.latency", "tool", toolName, "type", "READ")
                    .record(elapsedMs, TimeUnit.MILLISECONDS);
            span.setStatus(StatusCode.OK);
            return json;
        } catch (RuntimeException | JsonProcessingException ex) {
            store.insertToolCall(ctx.conversationId(), null, ctx.userId(), "", toolName, "READ",
                    "", "FAILED", elapsedMs(start), ctx.traceId());
            meterRegistry.counter("flashmall.ai.tool.calls", "tool", toolName, "type", "READ",
                    "result", "error").increment();
            AiTracing.error(span, "TOOL_ERROR", ex);
            if (ex instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "查询结果处理失败，请稍后重试");
        } finally {
            span.end();
        }
    }

    public String readCached(AiTurnContext ctx, String toolName, Supplier<Object> supplier) {
        requireContext(ctx);
        String cached = ctx.cachedRead(toolName);
        if (cached != null) {
            meterRegistry.counter("flashmall.ai.tool.cache", "tool", toolName, "result", "hit").increment();
            return cached;
        }
        String json = read(ctx, toolName, supplier);
        ctx.cacheRead(toolName, json);
        return json;
    }

    public String write(AiTurnContext ctx, String toolName, Function<String, String> business) {
        requireContext(ctx);
        Span span = tracing.startSpan(ctx.trace(), "ai.tool." + toolName);
        span.setAttribute("ai.tool.name", toolName);
        span.setAttribute("ai.tool.type", "WRITE");
        try {
            String message = actionService.executeApprovedAction(ctx, toolName, business);
            span.setStatus(StatusCode.OK);
            return message;
        } catch (RuntimeException ex) {
            AiTracing.error(span, "ACTION_EXECUTION_FAILED", ex);
            throw ex;
        } finally {
            span.end();
        }
    }

    private static void requireContext(AiTurnContext ctx) {
        if (ctx == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录信息已失效，请重新登录");
        }
    }

    private static int elapsedMs(long startNanos) {
        return (int) Math.max(0, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return "";
        }
        String value = phone.trim();
        if (value.length() <= 4) {
            return "****";
        }
        if (value.length() <= 7) {
            return value.charAt(0) + "****" + value.substring(value.length() - 1);
        }
        return value.substring(0, 3) + "****" + value.substring(value.length() - 4);
    }

    public static String maskAddress(String address) {
        if (address == null || address.isBlank()) {
            return "";
        }
        String value = address.trim();
        if (value.length() <= 6) {
            return "****";
        }
        return value.substring(0, Math.min(8, value.length())) + "****";
    }
}
