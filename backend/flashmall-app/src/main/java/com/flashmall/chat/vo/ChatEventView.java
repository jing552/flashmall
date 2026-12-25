package com.flashmall.chat.vo;

public record ChatEventView(
        String type,
        ChatConversationView conversation,
        ChatMessageView message) {
}
