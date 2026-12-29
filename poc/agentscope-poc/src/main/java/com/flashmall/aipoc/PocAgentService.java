package com.flashmall.aipoc;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.message.UserMessage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
public class PocAgentService {

    private final ReActAgent agent;
    private final PocTools tools;
    private final Map<String, List<ToolUseBlock>> pendingConfirmations = new ConcurrentHashMap<>();

    public PocAgentService(ReActAgent pocAgent, PocTools tools) {
        this.agent = pocAgent;
        this.tools = tools;
    }

    public Flux<AgentEvent> streamChat(String userId, String sessionId, String message) {
        return agent.streamEvents(List.of(new UserMessage(message)), runtimeContext(userId, sessionId))
                .doOnNext(event -> {
                    if (event instanceof RequireUserConfirmEvent confirmEvent) {
                        pendingConfirmations.put(sessionKey(userId, sessionId), confirmEvent.getToolCalls());
                    }
                });
    }

    public Flux<AgentEvent> resume(String userId, String sessionId, boolean approved) {
        List<ToolUseBlock> pending = pendingConfirmations.remove(sessionKey(userId, sessionId));
        if (pending == null || pending.isEmpty()) {
            return Flux.error(new IllegalStateException("No pending confirmation for session"));
        }
        List<ConfirmResult> results = pending.stream()
                .map(toolCall -> approved
                        ? new ConfirmResult(true, toolCall)
                        : new ConfirmResult(false, toolCall, null, "用户已取消该操作"))
                .toList();
        Map<String, Object> metadata = Map.of(Msg.METADATA_CONFIRM_RESULTS, results);
        Msg resumeMsg = Msg.builder()
                .name("user")
                .role(MsgRole.USER)
                .textContent(approved ? "用户已确认执行" : "用户已取消执行")
                .metadata(metadata)
                .build();
        return agent.streamEvents(List.of(resumeMsg), runtimeContext(userId, sessionId));
    }

    public ReActAgent agent() {
        return agent;
    }

    public List<String> executedWriteActions() {
        return tools.addedCartActions();
    }

    private static RuntimeContext runtimeContext(String userId, String sessionId) {
        return RuntimeContext.builder()
                .userId(userId)
                .sessionId(sessionId)
                .put(UserContext.class, new UserContext(userId))
                .build();
    }

    private static String sessionKey(String userId, String sessionId) {
        return userId + ":" + sessionId;
    }
}
