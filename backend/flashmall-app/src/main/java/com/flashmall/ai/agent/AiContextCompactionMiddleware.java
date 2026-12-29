package com.flashmall.ai.agent;

import com.flashmall.ai.config.AiProperties;
import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.ai.observability.AiTracing;
import com.flashmall.ai.provider.AiModelResolver;
import com.flashmall.ai.service.AiConversationService;
import com.flashmall.ai.store.AiStore;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.middleware.ModelCallInput;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.state.AgentState;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

@Component
public class AiContextCompactionMiddleware implements MiddlewareBase {

    private static final Logger log = LoggerFactory.getLogger(AiContextCompactionMiddleware.class);

    private final AiProperties properties;
    private final AiModelResolver modelResolver;
    private final AiConversationService conversationService;
    private final AiStore store;
    private final MeterRegistry meterRegistry;

    public AiContextCompactionMiddleware(AiProperties properties, AiModelResolver modelResolver,
                                         AiConversationService conversationService, AiStore store,
                                         MeterRegistry meterRegistry) {
        this.properties = properties;
        this.modelResolver = modelResolver;
        this.conversationService = conversationService;
        this.store = store;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public Flux<AgentEvent> onModelCall(Agent agent, RuntimeContext ctx, ModelCallInput input,
                                        Function<ModelCallInput, Flux<AgentEvent>> next) {
        if (!Boolean.TRUE.equals(properties.summaryEnabled())) {
            return next.apply(input);
        }
        try {
            AgentState state = ctx.getAgentState();
            if (state == null || state.getContext() == null || state.getContext().isEmpty()) {
                return next.apply(input);
            }
            List<Msg> oldContext = new ArrayList<>(state.getContext());
            int turns = countUserTurns(oldContext);
            if (turns < properties.compactMinTurns()) {
                return next.apply(input);
            }
            int window = modelResolver.contextWindowTokens();
            double triggerRatio = properties.compactTriggerRatio();
            double targetRatio = properties.compactTargetRatio();
            int estimated = estimateTokens(oldContext);
            if (estimated < window * triggerRatio) {
                return next.apply(input);
            }

            int boundary = recentBoundaryIndex(oldContext, properties.keepRecentTurns());
            if (boundary <= 0) {
                return next.apply(input);
            }
            int targetTokens = (int) Math.floor(window * targetRatio);
            List<Msg> compacted = new ArrayList<>(oldContext);

            // Step 1: replace earliest tool results with placeholders until under target.
            boolean replacedAny = false;
            for (int i = 0; i < boundary && estimateTokens(compacted) > targetTokens; i++) {
                Msg msg = compacted.get(i);
                Msg replaced = replaceOldestToolResult(msg);
                if (replaced != msg) {
                    compacted.set(i, replaced);
                    replacedAny = true;
                }
            }
            if (replacedAny) {
                meterRegistry.counter("flashmall.ai.context.compactions", "stage", "tool_placeholder").increment();
                log.info("AI context compaction replaced early tool results; estimatedTokens={}->{}",
                        estimated, estimateTokens(compacted));
            }

            boolean summarized = false;
            if (estimateTokens(compacted) > targetTokens) {
                int boundaryNow = recentBoundaryIndex(compacted, properties.keepRecentTurns());
                if (boundaryNow > 0) {
                    String summary = summarize(input, compacted.subList(0, boundaryNow), ctx);
                    if (summary != null && !summary.isBlank()) {
                        Msg summaryMsg = Msg.builder()
                                .name("history_summary")
                                .role(MsgRole.ASSISTANT)
                                .textContent("[历史对话摘要]\n" + summary)
                                .build();
                        List<Msg> nextContext = new ArrayList<>();
                        nextContext.add(summaryMsg);
                        nextContext.addAll(compacted.subList(boundaryNow, compacted.size()));
                        compacted = nextContext;
                        summarized = true;
                        meterRegistry.counter("flashmall.ai.context.compactions", "stage", "summary").increment();
                        AiTurnContext turn = ctx.get(AiTurnContext.class);
                        if (turn != null) {
                            conversationService.updateSummary(turn.conversationId(), summary);
                        }
                        log.info("AI context summarized; estimatedTokens={}", estimateTokens(compacted));
                    }
                }
            }

            if (!replacedAny && !summarized) {
                return next.apply(input);
            }
            state.contextMutable().clear();
            state.contextMutable().addAll(compacted);
            List<Msg> nextMessages = rebuildModelMessages(input.messages(), oldContext, compacted);
            ModelCallInput nextInput = new ModelCallInput(nextMessages, input.tools(), input.options(), input.model());
            return next.apply(nextInput);
        } catch (RuntimeException ex) {
            log.warn("AI context compaction failed; using original context: {}", ex.getMessage());
            return next.apply(input);
        }
    }

    private String summarize(ModelCallInput input, List<Msg> oldMessages, RuntimeContext ctx) {
        long start = System.nanoTime();
        int promptTokens = 0;
        int completionTokens = 0;
        int totalTokens = 0;
        String status = "SUCCESS";
        String errorCategory = "";
        try {
            String transcript = transcript(oldMessages);
            List<Msg> summaryMessages = List.of(
                    Msg.builder().name("system").role(MsgRole.SYSTEM)
                            .textContent("你是 FlashMall AI 客服历史对话压缩助手。请用简洁中文总结历史对话中用户的关键信息、查询结果、待办和未完成事项，不要编造，不要输出无关内容。")
                            .build(),
                    Msg.builder().name("user").role(MsgRole.USER)
                            .textContent("请总结以下历史对话（保留关键订单/商品/售后/积分信息与用户偏好）：\n" + transcript)
                            .build());
            GenerateOptions options = GenerateOptions.builder()
                    .stream(false)
                    .temperature(0.2)
                    .maxTokens(properties.summaryMaxTokens())
                    .build();
            List<ChatResponse> responses = modelResolver.summaryModel()
                    .stream(summaryMessages, null, options)
                    .collectList()
                    .block(Duration.ofSeconds(30));
            StringBuilder text = new StringBuilder();
            if (responses != null) {
                for (ChatResponse response : responses) {
                    if (response.getContent() != null) {
                        for (ContentBlock block : response.getContent()) {
                            if (block instanceof TextBlock textBlock) {
                                text.append(textBlock.getText());
                            }
                        }
                    }
                    ChatUsage usage = response.getUsage();
                    if (usage != null) {
                        promptTokens += usage.getInputTokens();
                        completionTokens += usage.getOutputTokens();
                        totalTokens += usage.getTotalTokens() > 0
                                ? usage.getTotalTokens() : usage.getInputTokens() + usage.getOutputTokens();
                    }
                }
            }
            String summary = text.toString().trim();
            return summary.length() > 4000 ? summary.substring(0, 4000) : summary;
        } catch (RuntimeException ex) {
            status = "FAILED";
            errorCategory = "SUMMARY_FAILED";
            log.warn("AI summary model call failed: {}", ex.getMessage());
            return null;
        } finally {
            AiTurnContext turn = ctx.get(AiTurnContext.class);
            if (turn != null) {
                int latencyMs = (int) Math.max(0, (System.nanoTime() - start) / 1_000_000L);
                store.insertModelCall(turn.conversationId(), turn.assistantMessageId(), turn.userId(),
                        "SUMMARY", modelResolver.providerName(), modelResolver.modelName(),
                        promptTokens, completionTokens, totalTokens, latencyMs, status, errorCategory,
                        turn.traceId());
            }
        }
    }

    private static String transcript(List<Msg> messages) {
        StringBuilder sb = new StringBuilder();
        for (Msg msg : messages) {
            String role = msg.getRole() == null ? "user" : msg.getRole().name();
            String content = describeMessage(msg);
            if (content.isBlank()) {
                continue;
            }
            sb.append(role).append(": ").append(content).append("\n");
            if (sb.length() > 12000) {
                return sb.substring(0, 12000);
            }
        }
        return sb.toString();
    }

    private static String describeMessage(Msg msg) {
        StringBuilder sb = new StringBuilder();
        if (msg.getContent() != null) {
            for (ContentBlock block : msg.getContent()) {
                if (block instanceof TextBlock text) {
                    sb.append(text.getText()).append(" ");
                } else if (block instanceof ToolUseBlock toolUse) {
                    sb.append("[调用工具 ").append(toolUse.getName()).append(" 参数 ")
                            .append(toolUse.getInput()).append("] ");
                } else if (block instanceof ToolResultBlock toolResult) {
                    sb.append("[工具 ").append(toolResult.getName()).append(" 结果 ");
                    if (toolResult.getOutput() != null) {
                        for (ContentBlock out : toolResult.getOutput()) {
                            if (out instanceof TextBlock t) {
                                sb.append(t.getText());
                            }
                        }
                    }
                    sb.append("] ");
                }
            }
        }
        String value = sb.toString().trim();
        return value.length() > 500 ? value.substring(0, 500) + "…" : value;
    }

    private static Msg replaceOldestToolResult(Msg msg) {
        if (msg.getContent() == null || msg.getContent().isEmpty()) {
            return msg;
        }
        boolean changed = false;
        List<ContentBlock> newBlocks = new ArrayList<>();
        for (ContentBlock block : msg.getContent()) {
            if (!changed && block instanceof ToolResultBlock result && result.getOutput() != null
                    && result.getOutput().stream().anyMatch(b -> b instanceof TextBlock text && !text.getText().startsWith("[历史工具结果已压缩"))) {
                String placeholder = "[历史工具结果已压缩：" + result.getName()
                        + "，如需最新数据可重新调用工具查询]";
                newBlocks.add(new ToolResultBlock(result.getId(), result.getName(),
                        List.of(TextBlock.builder().text(placeholder).build()),
                        result.getMetadata(), result.getState()));
                changed = true;
            } else {
                newBlocks.add(block);
            }
        }
        return changed ? msg.withContent(newBlocks) : msg;
    }

    private static int recentBoundaryIndex(List<Msg> messages, int keepRecentTurns) {
        int seen = 0;
        for (int i = messages.size() - 1; i >= 0; i--) {
            Msg msg = messages.get(i);
            if (msg.getRole() == MsgRole.USER && msg.getContent() != null
                    && msg.getContent().stream().anyMatch(b -> b instanceof TextBlock text && !text.getText().isBlank())) {
                seen++;
                if (seen == keepRecentTurns) {
                    return i;
                }
            }
        }
        return 0;
    }

    private static int countUserTurns(List<Msg> messages) {
        int count = 0;
        for (Msg msg : messages) {
            if (msg.getRole() == MsgRole.USER && msg.getContent() != null
                    && msg.getContent().stream().anyMatch(b -> b instanceof TextBlock text && !text.getText().isBlank())) {
                count++;
            }
        }
        return count;
    }

    public static int estimateTokens(List<Msg> messages) {
        long chars = 0;
        for (Msg msg : messages) {
            if (msg.getContent() == null) {
                continue;
            }
            for (ContentBlock block : msg.getContent()) {
                if (block instanceof TextBlock text) {
                    chars += text.getText() == null ? 0 : text.getText().length();
                } else if (block instanceof ToolUseBlock toolUse) {
                    chars += 40 + String.valueOf(toolUse.getInput()).length();
                } else if (block instanceof ToolResultBlock result) {
                    chars += 40;
                    if (result.getOutput() != null) {
                        for (ContentBlock out : result.getOutput()) {
                            if (out instanceof TextBlock text && text.getText() != null) {
                                chars += text.getText().length();
                            }
                        }
                    }
                }
            }
        }
        return (int) Math.max(1, (chars + 1) / 2);
    }

    private static List<Msg> rebuildModelMessages(List<Msg> originalMessages, List<Msg> oldContext,
                                                  List<Msg> newContext) {
        int prefix = originalMessages.size() - oldContext.size();
        List<Msg> result = new ArrayList<>();
        if (prefix > 0) {
            result.addAll(originalMessages.subList(0, prefix));
        } else if (!originalMessages.isEmpty() && originalMessages.get(0).getRole() == MsgRole.SYSTEM) {
            result.add(originalMessages.get(0));
        }
        result.addAll(newContext);
        return result;
    }
}
