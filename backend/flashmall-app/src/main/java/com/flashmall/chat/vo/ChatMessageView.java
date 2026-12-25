package com.flashmall.chat.vo;

import com.flashmall.chat.entity.ChatMessage;
import java.time.LocalDateTime;

public record ChatMessageView(
        Long id,
        Long conversationId,
        Long senderId,
        String senderRole,
        String content,
        LocalDateTime createdAt,
        LocalDateTime readAt) {

    public static ChatMessageView from(ChatMessage message) {
        return new ChatMessageView(
                message.getId(),
                message.getConversationId(),
                message.getSenderId(),
                message.getSenderRole(),
                message.getContent(),
                message.getCreatedAt(),
                message.getReadAt());
    }
}
