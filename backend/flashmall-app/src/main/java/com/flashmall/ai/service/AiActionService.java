package com.flashmall.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.ai.config.AiProperties;
import com.flashmall.ai.model.AiActionCard;
import com.flashmall.ai.model.AiActionResult;
import com.flashmall.ai.model.AiActionView;
import com.flashmall.ai.model.AiPendingAction;
import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.ai.model.StoredToolCall;
import com.flashmall.ai.store.AiStore;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import io.agentscope.core.message.ToolCallState;
import io.agentscope.core.message.ToolUseBlock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AiActionService {

    private static final Logger log = LoggerFactory.getLogger(AiActionService.class);
    private static final TypeReference<List<StoredToolCall>> STORED_CALLS_TYPE = new TypeReference<>() {
    };

    private final AiStore store;
    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public AiActionService(AiStore store, AiProperties properties, ObjectMapper objectMapper,
                           PlatformTransactionManager transactionManager) {
        this.store = store;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public AiPendingAction createPendingAction(Long userId, Long conversationId, String replyId,
                                               List<ToolUseBlock> toolCalls, AiActionCard card,
                                               LocalDateTime now) {
        String actionNo = "ACT" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        String idempotencyKey = "ai-action-" + actionNo;
        LocalDateTime expiresAt = now.plus(properties.actionTtl());
        List<StoredToolCall> stored = toolCalls.stream()
                .map(call -> new StoredToolCall(call.getId(), call.getName(), call.getInput(),
                        call.getMetadata(), call.getState() == null ? "ASKING" : call.getState().name()))
                .toList();
        long id = store.insertAction(actionNo, userId, conversationId, replyId,
                toJson(stored), toJson(card), idempotencyKey, expiresAt, now);
        return store.findActionById(id).orElseThrow();
    }

    public Optional<AiActionView> findActionView(String actionNo, Long userId) {
        return store.findActionByNo(actionNo, userId).map(this::toView);
    }

    public void bindMessage(long actionId, long messageId) {
        store.bindActionMessage(actionId, messageId);
    }

    public AiActionView toView(AiPendingAction action) {
        return new AiActionView(
                action.actionNo(),
                action.status(),
                parseJson(action.previewJson()),
                action.expiresAt(),
                action.resultJson() == null ? null : parseJson(action.resultJson()));
    }

    public DecisionOutcome prepareDecision(String actionNo, Long userId, boolean approved) {
        LocalDateTime now = LocalDateTime.now();
        AiPendingAction action = store.findActionByNo(actionNo, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "操作不存在或已失效"));
        if (AiPendingAction.PENDING.equals(action.status())
                && action.expiresAt() != null && !action.expiresAt().isAfter(now)) {
            store.expireIfPending(actionNo, now);
            action = store.findActionByNo(actionNo, userId).orElse(action);
        }
        if (approved) {
            if (AiPendingAction.PENDING.equals(action.status())) {
                int updated = store.transitionActionByNo(actionNo, userId,
                        AiPendingAction.PENDING, AiPendingAction.APPROVED, now);
                action = store.findActionByNo(actionNo, userId).orElse(action);
                if (updated > 0) {
                    return new DecisionOutcome(action, readToolCalls(action.toolCallsJson()), true, null);
                }
            }
            if (AiPendingAction.APPROVED.equals(action.status())) {
                return new DecisionOutcome(action, List.of(), false, "操作正在处理中，请稍候");
            }
            return new DecisionOutcome(action, List.of(), false, terminalMessage(action));
        }
        if (AiPendingAction.PENDING.equals(action.status())) {
            int updated = store.transitionActionByNo(actionNo, userId,
                    AiPendingAction.PENDING, AiPendingAction.REJECTED, now);
            action = store.findActionByNo(actionNo, userId).orElse(action);
            if (updated > 0) {
                return new DecisionOutcome(action, readToolCalls(action.toolCallsJson()), true, null);
            }
        }
        if (AiPendingAction.REJECTED.equals(action.status())) {
            return new DecisionOutcome(action, readToolCalls(action.toolCallsJson()), false, "操作已取消");
        }
        return new DecisionOutcome(action, List.of(), false, terminalMessage(action));
    }

    public String executeApprovedAction(AiTurnContext ctx, String toolName,
                                        Function<String, String> business) {
        if (ctx == null || ctx.actionNo() == null) {
            throw new BusinessException(ErrorCode.CONFLICT, "请先确认操作后再执行");
        }
        String actionNo = ctx.actionNo();
        log.info("AI write action execution start: actionNo={}, tool={}, userId={}", actionNo, toolName, ctx.userId());
        long start = System.nanoTime();
        try {
            AiActionResult result = transactionTemplate.execute(status -> {
                LocalDateTime now = LocalDateTime.now();
                AiPendingAction action = store.findActionByNoForUpdate(actionNo)
                        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "操作不存在或已失效"));
                if (!action.userId().equals(ctx.userId())) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "操作不存在或已失效");
                }
                if (AiPendingAction.EXECUTED.equals(action.status())) {
                    return new AiActionResult(resultMessage(action));
                }
                if (!AiPendingAction.APPROVED.equals(action.status())) {
                    throw new BusinessException(ErrorCode.CONFLICT, "操作未确认或已失效，请重新发起");
                }
                if (action.expiresAt() != null && !action.expiresAt().isAfter(now)) {
                    throw new BusinessException(ErrorCode.CONFLICT, "操作已过期，请重新发起");
                }
                List<StoredToolCall> calls = readStoredCalls(action.toolCallsJson());
                if (calls.stream().noneMatch(call -> toolName.equals(call.name()))) {
                    throw new BusinessException(ErrorCode.CONFLICT, "确认动作与执行操作不一致");
                }
                ActionProgress progress = readProgress(action.resultJson());
                long totalForTool = calls.stream().filter(call -> toolName.equals(call.name())).count();
                long completedForTool = progress.completed().stream()
                        .filter(item -> toolName.equals(item.tool())).count();
                if (completedForTool >= totalForTool) {
                    return new AiActionResult(progress.message() == null || progress.message().isBlank()
                            ? resultMessage(action) : progress.message());
                }
                String message = business.apply(action.idempotencyKey());
                List<CompletedAction> completed = new ArrayList<>(progress.completed());
                completed.add(new CompletedAction(toolName, message));
                String combinedMessage = completed.stream()
                        .map(CompletedAction::message)
                        .reduce((left, right) -> left + "；" + right)
                        .orElse(message);
                if (completed.size() >= calls.size()) {
                    int updated = store.markActionExecuted(action.id(),
                            toJson(new AiActionResult(combinedMessage)), now);
                    if (updated == 0) {
                        AiPendingAction latest = store.findActionById(action.id()).orElse(action);
                        if (AiPendingAction.EXECUTED.equals(latest.status())) {
                            return new AiActionResult(resultMessage(latest));
                        }
                        throw new BusinessException(ErrorCode.CONFLICT, "操作状态已变化，请刷新后重试");
                    }
                    return new AiActionResult(combinedMessage);
                }
                int updated = store.updateActionResult(action.id(),
                        toJson(new ActionProgress(combinedMessage, completed)), now);
                if (updated == 0) {
                    throw new BusinessException(ErrorCode.CONFLICT, "操作状态已变化，请刷新后重试");
                }
                return new AiActionResult(message);
            });
            int durationMs = elapsedMs(start);
            store.insertToolCall(ctx.conversationId(), null, ctx.userId(), "", toolName, "WRITE",
                    actionNo, "SUCCESS", durationMs, ctx.traceId());
            return result == null ? "" : result.message();
        } catch (BusinessException ex) {
            markFailed(actionNo, userIdOf(ctx), ex.getMessage());
            int durationMs = elapsedMs(start);
            store.insertToolCall(ctx.conversationId(), null, ctx.userId(), "", toolName, "WRITE",
                    actionNo, "FAILED", durationMs, ctx.traceId());
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("AI write action {} failed", actionNo, ex);
            markFailed(actionNo, userIdOf(ctx), "操作执行失败，请稍后重试");
            store.insertToolCall(ctx.conversationId(), null, ctx.userId(), "", toolName, "WRITE",
                    actionNo, "FAILED", elapsedMs(start), ctx.traceId());
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "操作执行失败，请稍后重试");
        }
    }

    public List<AiPendingAction> findExpiredPending(LocalDateTime now) {
        return store.findExpiredPending(now, 50);
    }

    public boolean expireIfPending(String actionNo, LocalDateTime now) {
        return store.expireIfPending(actionNo, now) > 0;
    }

    public List<ToolUseBlock> readToolCalls(String json) {
        return toToolUseBlocks(readStoredCalls(json));
    }

    public static List<ToolUseBlock> toToolUseBlocks(List<StoredToolCall> stored) {
        List<ToolUseBlock> blocks = new ArrayList<>();
        if (stored == null) {
            return blocks;
        }
        for (StoredToolCall call : stored) {
            ToolCallState state = ToolCallState.ASKING;
            try {
                if (call.state() != null) {
                    state = ToolCallState.valueOf(call.state());
                }
            } catch (IllegalArgumentException ignored) {
                // default to ASKING
            }
            blocks.add(new ToolUseBlock(call.id(), call.name(), call.input() == null ? Map.of() : call.input(),
                    null, call.metadata(), state));
        }
        return blocks;
    }

    private List<StoredToolCall> readStoredCalls(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STORED_CALLS_TYPE);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to parse stored tool calls", ex);
            return List.of();
        }
    }

    private void markFailed(String actionNo, Long userId, String message) {
        try {
            store.findActionByNoInternal(actionNo).ifPresent(action -> {
                if (AiPendingAction.APPROVED.equals(action.status())) {
                    String safeMessage = message == null ? "操作执行失败" : truncate(message, 500);
                    store.markActionFailed(action.id(), safeMessage,
                            toJson(new AiActionResult(safeMessage)), LocalDateTime.now());
                }
            });
        } catch (RuntimeException ex) {
            log.warn("Failed to mark AI action {} as FAILED: {}", actionNo, ex.getMessage());
        }
    }

    private ActionProgress readProgress(String resultJson) {
        if (resultJson == null || resultJson.isBlank()) {
            return new ActionProgress(null, List.of());
        }
        try {
            JsonNode node = objectMapper.readTree(resultJson);
            String message = node.hasNonNull("message") ? node.get("message").asText() : null;
            List<CompletedAction> completed = new ArrayList<>();
            if (node.has("completed") && node.get("completed").isArray()) {
                for (JsonNode item : node.get("completed")) {
                    String tool = item.path("tool").asText("");
                    String itemMessage = item.path("message").asText("");
                    if (!tool.isBlank()) {
                        completed.add(new CompletedAction(tool, itemMessage));
                    }
                }
            }
            return new ActionProgress(message, completed);
        } catch (JsonProcessingException ex) {
            return new ActionProgress(null, List.of());
        }
    }

    private String resultMessage(AiPendingAction action) {
        if (action.resultJson() == null || action.resultJson().isBlank()) {
            return "操作已完成";
        }
        try {
            JsonNode node = objectMapper.readTree(action.resultJson());
            return node.path("message").asText("操作已完成");
        } catch (JsonProcessingException ex) {
            return "操作已完成";
        }
    }

    public static String terminalMessage(AiPendingAction action) {
        return switch (action.status()) {
            case AiPendingAction.EXECUTED -> "操作已执行完成";
            case AiPendingAction.REJECTED -> "操作已取消";
            case AiPendingAction.EXPIRED -> "操作已过期，请重新发起";
            case AiPendingAction.FAILED -> "操作执行失败，请重新发起";
            case AiPendingAction.APPROVED -> "操作正在处理中，请稍候";
            default -> "操作待确认";
        };
    }

    public JsonNode parseJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize AI action payload", ex);
        }
    }

    private static Long userIdOf(AiTurnContext ctx) {
        return ctx == null ? null : ctx.userId();
    }

    private static int elapsedMs(long startNanos) {
        return (int) Math.max(0, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    public record DecisionOutcome(AiPendingAction action, List<ToolUseBlock> toolCalls,
                                  boolean resume, String message) {
    }

    private record ActionProgress(String message, List<CompletedAction> completed) {
    }

    private record CompletedAction(String tool, String message) {
    }
}
