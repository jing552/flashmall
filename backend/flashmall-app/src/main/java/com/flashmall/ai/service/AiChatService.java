package com.flashmall.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.ai.action.AiActionPreviewService;
import com.flashmall.ai.config.AiAgentConfig;
import com.flashmall.ai.config.AiProperties;
import com.flashmall.ai.model.AiActionCard;
import com.flashmall.ai.model.AiActionView;
import com.flashmall.ai.model.AiConversation;
import com.flashmall.ai.model.AiLink;
import com.flashmall.ai.model.AiPendingAction;
import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.ai.observability.AiTracing;
import com.flashmall.ai.provider.AiModelResolver;
import com.flashmall.ai.store.AiStore;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.event.ModelCallEndEvent;
import io.agentscope.core.event.ModelCallStartEvent;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.model.ChatUsage;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

@Service
public class AiChatService {

    private static final Logger log = LoggerFactory.getLogger(AiChatService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter MINUTE_KEY = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final DateTimeFormatter DAY_KEY = DateTimeFormatter.ofPattern("yyyyMMdd");
    public static final String WELCOME = "我是 FlashMall AI 客服，可以帮你查询和推荐商品、查看订单与物流、查询售后进度、积分、优惠券、收藏和收货地址；也可以在确认后帮你加入/修改购物车、领取优惠券、收藏商品、每日签到，以及提交单店铺待支付订单。请问有什么可以帮你？";
    public static final String FALLBACK = "AI 客服暂时无法处理，请稍后再试";
    private static final long SSE_TIMEOUT_MS = 120_000L;

    private final AiProperties properties;
    private final ReActAgent agent;
    private final AiConversationService conversationService;
    private final AiActionService actionService;
    private final AiActionPreviewService previewService;
    private final AiTracing tracing;
    private final AiModelResolver modelResolver;
    private final AiStore store;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;
    private final MeterRegistry meterRegistry;
    private final AiCostGuard costGuard;

    public AiChatService(AiProperties properties, ReActAgent aiCustomerServiceAgent,
                         AiConversationService conversationService, AiActionService actionService,
                         AiActionPreviewService previewService, AiTracing tracing,
                         AiModelResolver modelResolver, AiStore store, ObjectMapper objectMapper,
                         StringRedisTemplate redisTemplate, MeterRegistry meterRegistry,
                         AiCostGuard costGuard) {
        this.properties = properties;
        this.agent = aiCustomerServiceAgent;
        this.conversationService = conversationService;
        this.actionService = actionService;
        this.previewService = previewService;
        this.tracing = tracing;
        this.modelResolver = modelResolver;
        this.store = store;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
        this.meterRegistry = meterRegistry;
        this.costGuard = costGuard;
    }

    public boolean enabled() {
        return Boolean.TRUE.equals(properties.enabled());
    }

    public void requireEnabled() {
        if (!enabled()) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "AI 客服暂未开放，请稍后再试");
        }
    }

    public Map<String, Object> config() {
        return Map.of("enabled", enabled(), "welcome", WELCOME);
    }

    public SseEmitter chat(Long userId, String conversationNo, String rawMessage) {
        requireEnabled();
        String message = rawMessage == null ? "" : rawMessage.trim();
        if (message.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请输入消息内容");
        }
        if (message.length() > properties.maxInputChars()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "消息不能超过 " + properties.maxInputChars() + " 个字符，请精简后再试");
        }
        checkRateLimit(userId);
        costGuard.ensureWithinLimit(userId);
        AiConversation conversation = (conversationNo == null || conversationNo.isBlank())
                ? conversationService.createConversation(userId)
                : conversationService.requireOwned(conversationNo, userId);
        conversationService.updateAutoTitle(conversation.id(), userId, message);
        AiTracing.TraceHandle trace = tracing.startTurn(conversation.conversationNo());
        AiTurnContext turnContext = new AiTurnContext(conversation.id(), conversation.conversationNo(),
                userId, trace);
        LocalDateTime now = LocalDateTime.now();
        conversationService.appendMessage(conversation.id(), userId, "USER", "TEXT", message, null,
                trace.traceId(), now);
        StreamState state = new StreamState(userId, conversation, turnContext, trace);
        AiSseSink sink = state.sink;
        sink.send("session", Map.of("conversationNo", conversation.conversationNo()));
        RuntimeContext runtimeContext = runtimeContext(turnContext);
        Flux<AgentEvent> events = agent.streamEvents(List.of(new UserMessage(message)), runtimeContext);
        runStream(state, events);
        return sink.emitter();
    }

    public SseEmitter confirmAction(Long userId, String actionNo, Boolean approved) {
        requireEnabled();
        checkRateLimit(userId);
        costGuard.ensureWithinLimit(userId);
        boolean approve = Boolean.TRUE.equals(approved);
        AiActionService.DecisionOutcome outcome = actionService.prepareDecision(actionNo, userId, approve);
        AiPendingAction action = outcome.action();
        AiConversation conversation = conversationService.requireOwnedById(action.conversationId(), userId);
        AiTracing.TraceHandle trace = tracing.startTurn(conversation.conversationNo());
        AiTurnContext turnContext = new AiTurnContext(conversation.id(), conversation.conversationNo(),
                userId, trace);
        turnContext.setActionNo(actionNo);
        StreamState state = new StreamState(userId, conversation, turnContext, trace);
        state.confirmActionNo = actionNo;
        AiSseSink sink = state.sink;
        sink.send("session", Map.of("conversationNo", conversation.conversationNo()));
        if (!outcome.resume()) {
            sendActionResult(state);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - state.startedNanos);
            sink.send("message_end", Map.of("conversationNo", conversation.conversationNo(),
                    "status", "action_" + action.status().toLowerCase(),
                    "links", List.of(), "traceId", trace.traceId(), "elapsedMs", elapsedMs));
            endTurn(state, "ok");
            sink.complete();
            return sink.emitter();
        }
        List<ConfirmResult> results = outcome.toolCalls().stream()
                .map(toolCall -> approve ? new ConfirmResult(true, toolCall)
                        : new ConfirmResult(false, toolCall, null, "用户已取消该操作"))
                .toList();
        Msg resumeMsg = Msg.builder()
                .name("user")
                .role(MsgRole.USER)
                .textContent(approve ? "用户已确认执行" : "用户已取消执行")
                .metadata(Map.of(Msg.METADATA_CONFIRM_RESULTS, results))
                .build();
        RuntimeContext runtimeContext = runtimeContext(turnContext);
        Flux<AgentEvent> events = agent.streamEvents(List.of(resumeMsg), runtimeContext);
        runStream(state, events);
        return sink.emitter();
    }

    public AiActionView getActionView(Long userId, String actionNo) {
        requireEnabled();
        return actionService.findActionView(actionNo, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "操作不存在或已失效"));
    }

    public void expireAction(AiPendingAction action) {
        try {
            List<ToolUseBlock> toolCalls = actionService.readToolCalls(action.toolCallsJson());
            if (toolCalls.isEmpty()) {
                return;
            }
            AiConversation conversation = conversationService.requireOwnedById(action.conversationId(), action.userId());
            AiTracing.TraceHandle trace = tracing.startTurn(conversation.conversationNo());
            AiTurnContext turnContext = new AiTurnContext(conversation.id(), conversation.conversationNo(),
                    action.userId(), trace);
            turnContext.setActionNo(action.actionNo());
            List<ConfirmResult> results = toolCalls.stream()
                    .map(tc -> new ConfirmResult(false, tc, null, "操作确认已超时，已自动取消"))
                    .toList();
            Msg resumeMsg = Msg.builder()
                    .name("user")
                    .role(MsgRole.USER)
                    .textContent("操作确认已超时")
                    .metadata(Map.of(Msg.METADATA_CONFIRM_RESULTS, results))
                    .build();
            agent.call(List.of(resumeMsg), runtimeContext(turnContext))
                    .timeout(Duration.ofSeconds(20))
                    .block();
            tracing.endTurn(trace, "expired", null);
        } catch (RuntimeException ex) {
            log.warn("Failed to resume Agent after action expiry {}: {}", action.actionNo(), ex.getMessage());
        }
    }

    private void runStream(StreamState state, Flux<AgentEvent> events) {
        AtomicReference<Disposable> subscription = new AtomicReference<>();
        state.subscription = subscription;
        SseEmitter emitter = state.sink.emitter();
        emitter.onTimeout(() -> handleStreamError(state, new TimeoutException("SSE timeout")));
        emitter.onError(error -> cancelStream(state));
        Disposable disposable = events
                .timeout(properties.streamIdleTimeout())
                .subscribe(
                        event -> handleEvent(state, event),
                        error -> handleStreamError(state, error),
                        () -> finishStream(state));
        subscription.set(disposable);
    }

    private void handleEvent(StreamState state, AgentEvent event) {
        try {
            if (event instanceof TextBlockDeltaEvent deltaEvent) {
                String delta = deltaEvent.getDelta();
                if (delta != null && !delta.isEmpty()) {
                    state.text.append(delta);
                    state.sink.send("text_delta", Map.of("delta", delta));
                }
            } else if (event instanceof ModelCallStartEvent) {
                state.modelCallStartNanos = System.nanoTime();
                state.modelSpan = tracing.startSpan(state.trace, "ai.provider.call");
                state.modelSpan.setAttribute("ai.provider", modelResolver.providerName());
                state.modelSpan.setAttribute("ai.model", modelResolver.modelName());
            } else if (event instanceof ModelCallEndEvent endEvent) {
                recordModelCall(state, endEvent);
            } else if (event instanceof ToolCallStartEvent toolStart) {
                if (AiAgentConfig.READ_TOOLS.contains(toolStart.getToolCallName())) {
                    state.sink.send("tool_status", Map.of(
                            "tool", toolStart.getToolCallName(),
                            "label", toolLabel(toolStart.getToolCallName())));
                }
            } else if (event instanceof ToolResultEndEvent toolResult) {
                if (AiAgentConfig.WRITE_TOOLS.contains(toolResult.getToolCallName()) && state.confirmActionNo != null) {
                    sendActionResult(state);
                }
            } else if (event instanceof RequireUserConfirmEvent confirmEvent) {
                handlePause(state, confirmEvent);
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to handle AI event {}: {}", event.getType(), ex.getMessage());
        }
    }

    private void handlePause(StreamState state, RequireUserConfirmEvent confirmEvent) {
        if (!state.text.isEmpty()) {
            saveAssistantText(state, state.text.toString(), elapsedMs(state));
            state.text.setLength(0);
        }
        sendActionResult(state);
        AiActionCard card = previewService.buildCard(state.userId, confirmEvent.getToolCalls());
        LocalDateTime now = LocalDateTime.now();
        AiPendingAction action = actionService.createPendingAction(state.userId, state.conversation.id(),
                confirmEvent.getReplyId(), confirmEvent.getToolCalls(), card, now);
        String metadata = toJson(Map.of("actionNo", action.actionNo()));
        long messageId = conversationService.appendMessage(state.conversation.id(), state.userId,
                "ASSISTANT", "ACTION_CARD", card.title(), metadata, state.trace.traceId(), now);
        actionService.bindMessage(action.id(), messageId);
        state.lastMessageId = messageId;
        state.paused = true;
        state.sink.send("action_required", Map.of(
                "conversationNo", state.conversation.conversationNo(),
                "messageId", messageId,
                "action", actionService.toView(action)));
        meterRegistry.counter("flashmall.ai.actions", "status", "pending").increment();
    }

    private void recordModelCall(StreamState state, ModelCallEndEvent endEvent) {
        long latencyMs = state.modelCallStartNanos == 0 ? 0
                : TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - state.modelCallStartNanos);
        ChatUsage usage = endEvent.getUsage();
        int prompt = usage == null ? 0 : usage.getInputTokens();
        int completion = usage == null ? 0 : usage.getOutputTokens();
        int total = usage == null ? prompt + completion : usage.getTotalTokens() > 0
                ? usage.getTotalTokens() : prompt + completion;
        costGuard.recordTokens(state.userId, total);
        store.insertModelCall(state.conversation.id(), null, state.userId, "CHAT",
                modelResolver.providerName(), modelResolver.modelName(),
                usage == null ? null : prompt, usage == null ? null : completion,
                usage == null ? null : total, (int) latencyMs, "SUCCESS", "",
                state.trace.traceId());
        if (state.modelSpan != null) {
            state.modelSpan.setAttribute("ai.usage.prompt_tokens", prompt);
            state.modelSpan.setAttribute("ai.usage.completion_tokens", completion);
            state.modelSpan.setAttribute("ai.usage.total_tokens", total);
            state.modelSpan.setAttribute("ai.latency_ms", latencyMs);
            state.modelSpan.setStatus(io.opentelemetry.api.trace.StatusCode.OK);
            state.modelSpan.end();
            state.modelSpan = null;
        }
        meterRegistry.counter("flashmall.ai.provider.calls", "provider", modelResolver.providerName(),
                "model", modelResolver.modelName(), "result", "success").increment();
        meterRegistry.counter("flashmall.ai.provider.tokens", "provider", modelResolver.providerName(),
                "model", modelResolver.modelName(), "type", "prompt").increment(prompt);
        meterRegistry.counter("flashmall.ai.provider.tokens", "provider", modelResolver.providerName(),
                "model", modelResolver.modelName(), "type", "completion").increment(completion);
        meterRegistry.timer("flashmall.ai.provider.latency", "provider", modelResolver.providerName(),
                "model", modelResolver.modelName()).record(latencyMs, TimeUnit.MILLISECONDS);
        state.modelCallStartNanos = 0;
    }

    private void finishStream(StreamState state) {
        if (!state.claimFinished()) {
            return;
        }
        long elapsedMs = elapsedMs(state);
        try {
            if (!state.text.isEmpty()) {
                saveAssistantText(state, state.text.toString(), elapsedMs);
                state.text.setLength(0);
            } else if (!state.paused && state.lastMessageId == null) {
                saveAssistantText(state, FALLBACK, elapsedMs);
                state.sink.send("fallback", Map.of("message", FALLBACK));
                state.fallback = true;
            }
            sendActionResult(state);
            List<AiLink> links = state.turn.links();
            state.sink.send("message_end", Map.of(
                    "conversationNo", state.conversation.conversationNo(),
                    "messageId", state.lastMessageId == null ? 0 : state.lastMessageId,
                    "status", state.paused ? "awaiting_confirm" : "ok",
                    "links", links,
                    "traceId", state.trace.traceId(),
                    "elapsedMs", elapsedMs));
            recordChatResult(state, state.fallback ? "fallback" : "success");
            endTurn(state, state.fallback ? "fallback" : "ok");
        } finally {
            state.sink.complete();
        }
    }

    private void handleStreamError(StreamState state, Throwable error) {
        if (!state.claimFinished()) {
            return;
        }
        dispose(state.subscription);
        long elapsedMs = elapsedMs(state);
        boolean timeout = isTimeout(error);
        log.warn("AI chat stream failed, conversation={}, traceId={}, timeout={}: {}",
                state.conversation.conversationNo(), state.trace.traceId(), timeout, error.toString());
        if (state.modelSpan != null) {
            AiTracing.error(state.modelSpan, timeout ? "STREAM_TIMEOUT" : "PROVIDER_ERROR", error);
            state.modelSpan.end();
            state.modelSpan = null;
        }
        if (state.modelCallStartNanos > 0) {
            int latencyMs = (int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - state.modelCallStartNanos);
            String errorCategory = timeout ? "STREAM_TIMEOUT" : "PROVIDER_ERROR";
            store.insertModelCall(state.conversation.id(), null, state.userId, "CHAT",
                    modelResolver.providerName(), modelResolver.modelName(), null, null, null,
                    latencyMs, "FAILED", errorCategory, state.trace.traceId());
            meterRegistry.counter("flashmall.ai.provider.calls", "provider", modelResolver.providerName(),
                    "model", modelResolver.modelName(), "result", "error").increment();
            state.modelCallStartNanos = 0;
        }
        try {
            state.sink.send("fallback", Map.of("message", FALLBACK));
            saveAssistantText(state, FALLBACK, elapsedMs);
            sendActionResult(state);
            state.sink.send("message_end", Map.of(
                    "conversationNo", state.conversation.conversationNo(),
                    "messageId", state.lastMessageId == null ? 0 : state.lastMessageId,
                    "status", timeout ? "timeout" : "fallback",
                    "links", List.of(),
                    "traceId", state.trace.traceId(),
                    "elapsedMs", elapsedMs));
            recordChatResult(state, "fallback");
            endTurn(state, "fallback");
        } finally {
            state.sink.complete();
        }
    }

    private void cancelStream(StreamState state) {
        if (!state.claimFinished()) {
            return;
        }
        dispose(state.subscription);
        long elapsedMs = elapsedMs(state);
        try {
            if (!state.text.isEmpty()) {
                String partial = state.text.toString();
                state.text.setLength(0);
                saveAssistantText(state, partial, elapsedMs);
            }
        } finally {
            recordChatResult(state, "cancelled");
            endTurn(state, "cancelled");
            state.sink.complete();
        }
    }

    private static long elapsedMs(StreamState state) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - state.startedNanos);
    }

    private static boolean isTimeout(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 5; depth++) {
            if (current instanceof TimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void sendActionResult(StreamState state) {
        if (state.confirmActionNo == null) {
            return;
        }
        AiActionView view = actionService.findActionView(state.confirmActionNo, state.userId).orElse(null);
        if (view == null) {
            return;
        }
        state.sink.send("action_result", Map.of("action", view));
    }

    private void saveAssistantText(StreamState state, String content, long elapsedMs) {
        String metadata = toJson(Map.of("links", state.turn.links(), "elapsedMs", elapsedMs));
        long messageId = conversationService.appendMessage(state.conversation.id(), state.userId,
                "ASSISTANT", "TEXT", content, metadata, state.trace.traceId(), LocalDateTime.now());
        state.lastMessageId = messageId;
        state.turn.setAssistantMessageId(messageId);
    }

    private void recordChatResult(StreamState state, String result) {
        meterRegistry.counter("flashmall.ai.chat.requests", "result", result).increment();
        long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - state.startedNanos);
        Timer.builder("flashmall.ai.chat.duration").tag("result", result)
                .register(meterRegistry).record(durationMs, TimeUnit.MILLISECONDS);
    }

    private void endTurn(StreamState state, String status) {
        tracing.endTurn(state.trace, status, null);
    }

    private void checkRateLimit(Long userId) {
        try {
            LocalDateTime now = LocalDateTime.now(ZONE);
            String minuteKey = "flashmall:ai:ratelimit:minute:" + userId + ":" + MINUTE_KEY.format(now);
            String dayKey = "flashmall:ai:ratelimit:day:" + userId + ":" + DAY_KEY.format(now);
            Long minuteCount = redisTemplate.opsForValue().increment(minuteKey);
            if (minuteCount != null && minuteCount == 1) {
                redisTemplate.expire(minuteKey, Duration.ofMinutes(2));
            }
            if (minuteCount != null && minuteCount > properties.rateLimitPerMinute()) {
                meterRegistry.counter("flashmall.ratelimit.rejected", "bucket", "ai").increment();
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "AI 客服使用过于频繁，请稍后再试");
            }
            Long dayCount = redisTemplate.opsForValue().increment(dayKey);
            if (dayCount != null && dayCount == 1) {
                redisTemplate.expire(dayKey, Duration.ofDays(2));
            }
            if (dayCount != null && dayCount > properties.dailyMessageLimit()) {
                meterRegistry.counter("flashmall.ratelimit.rejected", "bucket", "ai").increment();
                throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "今日 AI 客服使用次数已用完，请明天再试");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("AI rate limit check failed, allowing request: {}", ex.getMessage());
        }
    }

    private RuntimeContext runtimeContext(AiTurnContext turnContext) {
        return RuntimeContext.builder()
                .userId(String.valueOf(turnContext.userId()))
                .sessionId(turnContext.conversationNo())
                .put(AiTurnContext.class, turnContext)
                .build();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }

    private static String toolLabel(String toolName) {
        return switch (toolName) {
            case "list_categories" -> "正在查询商品分类";
            case "search_products" -> "正在搜索商品";
            case "get_product_detail" -> "正在查看商品详情";
            case "list_claimable_coupons" -> "正在查询优惠券活动";
            case "get_points_overview", "list_points_ledger", "list_points_redemptions" -> "正在查询积分信息";
            case "list_my_coupons" -> "正在查询我的优惠券";
            case "list_my_orders", "get_order_detail" -> "正在查询我的订单";
            case "list_my_returns", "get_return_detail" -> "正在查询售后记录";
            case "list_my_favorites" -> "正在查询我的收藏";
            case "list_my_addresses" -> "正在查询收货地址";
            case "search_knowledge_base" -> "正在查询知识库";
            case "get_user_profile" -> "正在读取用户偏好";
            case "recommend_products" -> "正在按偏好推荐商品";
            case "cancel_order" -> "正在取消订单";
            case "confirm_receipt" -> "正在确认收货";
            default -> "正在处理";
        };
    }

    private static void dispose(AtomicReference<Disposable> ref) {
        if (ref == null) {
            return;
        }
        Disposable disposable = ref.get();
        if (disposable != null && !disposable.isDisposed()) {
            disposable.dispose();
        }
    }

    private final class StreamState {
        final Long userId;
        final AiConversation conversation;
        final AiTurnContext turn;
        final AiTracing.TraceHandle trace;
        final AiSseSink sink;
        final long startedNanos = System.nanoTime();
        final StringBuilder text = new StringBuilder();
        AtomicReference<Disposable> subscription;
        private boolean finished;
        boolean paused;
        boolean fallback;
        Long lastMessageId;
        String confirmActionNo;
        long modelCallStartNanos;
        io.opentelemetry.api.trace.Span modelSpan;

        StreamState(Long userId, AiConversation conversation, AiTurnContext turn, AiTracing.TraceHandle trace) {
            this.userId = userId;
            this.conversation = conversation;
            this.turn = turn;
            this.trace = trace;
            this.sink = new AiSseSink(new SseEmitter(SSE_TIMEOUT_MS), objectMapper);
            this.sink.setOnDisconnect(() -> cancelStream(this));
        }

        synchronized boolean claimFinished() {
            if (finished) {
                return false;
            }
            finished = true;
            return true;
        }
    }
}
