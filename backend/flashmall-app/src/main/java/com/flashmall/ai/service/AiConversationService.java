package com.flashmall.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.ai.model.AiActionView;
import com.flashmall.ai.model.AiConversation;
import com.flashmall.ai.model.AiConversationView;
import com.flashmall.ai.model.AiFeedbackView;
import com.flashmall.ai.model.AiMessage;
import com.flashmall.ai.model.AiMessageView;
import com.flashmall.ai.provider.AiModelResolver;
import com.flashmall.ai.store.AiStore;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import io.agentscope.core.state.AgentStateStore;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AiConversationService {

    private static final Logger log = LoggerFactory.getLogger(AiConversationService.class);
    private static final int MAX_TITLE_LENGTH = 30;

    private final AiStore store;
    private final AiActionService actionService;
    private final AiModelResolver modelResolver;
    private final AgentStateStore stateStore;
    private final ObjectMapper objectMapper;

    public AiConversationService(AiStore store, AiActionService actionService,
                                 AiModelResolver modelResolver, AgentStateStore stateStore,
                                 ObjectMapper objectMapper) {
        this.store = store;
        this.actionService = actionService;
        this.modelResolver = modelResolver;
        this.stateStore = stateStore;
        this.objectMapper = objectMapper;
    }

    public AiConversation createConversation(Long userId) {
        String conversationNo = "conv" + UUID.randomUUID().toString().replace("-", "");
        long id = store.insertConversation(conversationNo, userId,
                modelResolver.providerName(), modelResolver.modelName(), LocalDateTime.now());
        return store.findConversationByIdInternal(id).orElseThrow();
    }

    public AiConversation requireOwned(String conversationNo, Long userId) {
        return store.findConversationByNo(conversationNo, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "会话不存在或无权访问"));
    }

    public AiConversation requireOwnedById(Long conversationId, Long userId) {
        return store.findConversationById(conversationId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "会话不存在或无权访问"));
    }

    public PageResult<AiConversationView> listConversations(Long userId, long page, long size) {
        long offset = (page - 1) * size;
        List<AiConversationView> views = store.listConversations(userId, offset, size).stream()
                .map(this::toView)
                .toList();
        return new PageResult<>(views, store.countConversations(userId), page, size);
    }

    public PageResult<AiMessageView> listMessages(String conversationNo, Long userId, long page, long size) {
        AiConversation conversation = requireOwned(conversationNo, userId);
        long offset = (page - 1) * size;
        List<AiMessage> messages = store.listMessages(conversation.id(), userId, size, offset);
        Map<Long, AiFeedbackView> feedbackByMessage = new java.util.HashMap<>();
        if (!messages.isEmpty()) {
            for (AiFeedbackView feedback : store.findFeedbackByMessageIds(userId,
                    messages.stream().map(AiMessage::id).toList())) {
                feedbackByMessage.put(feedback.messageId(), feedback);
            }
        }
        List<AiMessageView> views = new ArrayList<>();
        for (AiMessage message : messages) {
            JsonNode metadata = parseJson(message.metadata());
            AiActionView action = null;
            if ("ACTION_CARD".equals(message.messageType()) && metadata != null
                    && metadata.hasNonNull("actionNo")) {
                action = actionService.findActionView(metadata.get("actionNo").asText(), userId).orElse(null);
            }
            views.add(new AiMessageView(message.id(), message.role(), message.messageType(),
                    message.content(), metadata, action, message.createdAt(),
                    feedbackByMessage.get(message.id())));
        }
        return new PageResult<>(views, store.countMessages(conversation.id(), userId), page, size);
    }

    public AiConversationView rename(String conversationNo, Long userId, String title) {
        String normalized = title == null ? "" : title.trim();
        if (normalized.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "会话标题不能为空");
        }
        if (normalized.length() > 100) {
            normalized = normalized.substring(0, 100);
        }
        int updated = store.updateConversationTitle(conversationNo, userId, normalized, LocalDateTime.now());
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在或无权访问");
        }
        return toView(requireOwned(conversationNo, userId));
    }

    @Transactional
    public void deleteConversation(String conversationNo, Long userId) {
        AiConversation conversation = requireOwned(conversationNo, userId);
        store.deleteConversationData(conversation.id(), userId);
        try {
            stateStore.delete(String.valueOf(userId), conversation.conversationNo());
        } catch (RuntimeException ex) {
            log.warn("Failed to delete AgentScope state for conversation {}: {}",
                    conversationNo, ex.getMessage());
        }
    }

    public long appendMessage(Long conversationId, Long userId, String role, String messageType,
                              String content, String metadata, String traceId, LocalDateTime now) {
        return store.insertMessage(conversationId, userId, role, messageType, content, metadata, traceId, now);
    }

    public void updateAutoTitle(Long conversationId, Long userId, String firstUserMessage) {
        AiConversation conversation = store.findConversationById(conversationId, userId).orElse(null);
        if (conversation == null || !"新对话".equals(conversation.title())) {
            return;
        }
        String title = firstUserMessage == null ? "" : firstUserMessage.trim().replaceAll("\\s+", " ");
        if (title.length() > MAX_TITLE_LENGTH) {
            title = title.substring(0, MAX_TITLE_LENGTH) + "…";
        }
        if (!title.isEmpty()) {
            store.updateConversationTitle(conversation.conversationNo(), userId, title, LocalDateTime.now());
        }
    }

    public void updateMessageMetadata(Long messageId, String metadata) {
        store.updateMessageMetadata(messageId, metadata);
    }

    public void updateSummary(Long conversationId, String summary) {
        store.updateConversationSummary(conversationId, summary, null, LocalDateTime.now());
    }

    private AiConversationView toView(AiConversation conversation) {
        return new AiConversationView(conversation.conversationNo(), conversation.title(),
                conversation.lastMessageAt(), conversation.createdAt(), conversation.updatedAt());
    }

    private JsonNode parseJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }
}
