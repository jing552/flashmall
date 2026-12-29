package com.flashmall.ai.model;

import com.flashmall.ai.observability.AiTracing;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-call context injected through AgentScope RuntimeContext, never visible to the model.
 */
public class AiTurnContext {

    private final Long conversationId;
    private final String conversationNo;
    private final Long userId;
    private final AiTracing.TraceHandle trace;
    private final List<AiLink> links = new ArrayList<>();
    private final Map<String, String> readCache = new ConcurrentHashMap<>();
    private volatile Long assistantMessageId;
    private volatile String actionNo;
    private volatile Long toolCallStartNanos;

    public AiTurnContext(Long conversationId, String conversationNo, Long userId,
                         AiTracing.TraceHandle trace) {
        this.conversationId = conversationId;
        this.conversationNo = conversationNo;
        this.userId = userId;
        this.trace = trace;
    }

    public Long conversationId() {
        return conversationId;
    }

    public String conversationNo() {
        return conversationNo;
    }

    public Long userId() {
        return userId;
    }

    public AiTracing.TraceHandle trace() {
        return trace;
    }

    public String traceId() {
        return trace == null ? "" : trace.traceId();
    }

    public synchronized void addLink(String title, String url) {
        if (title == null || title.isBlank() || url == null || url.isBlank()) {
            return;
        }
        for (AiLink existing : links) {
            if (existing.url().equals(url)) {
                return;
            }
        }
        if (links.size() < 5) {
            links.add(new AiLink(title, url));
        }
    }

    public synchronized List<AiLink> links() {
        return List.copyOf(links);
    }

    public String cachedRead(String key) {
        return key == null ? null : readCache.get(key);
    }

    public void cacheRead(String key, String value) {
        if (key != null && value != null) {
            readCache.put(key, value);
        }
    }

    public Long assistantMessageId() {
        return assistantMessageId;
    }

    public void setAssistantMessageId(Long assistantMessageId) {
        this.assistantMessageId = assistantMessageId;
    }

    public String actionNo() {
        return actionNo;
    }

    public void setActionNo(String actionNo) {
        this.actionNo = actionNo;
    }
}
