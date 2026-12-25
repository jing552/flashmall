package com.flashmall.chat.vo;

import java.time.LocalDateTime;

public record ChatConversationView(
        Long id,
        Long buyerId,
        String buyerUsername,
        String buyerNickname,
        Long shopId,
        String shopName,
        Long productId,
        String productName,
        String productImage,
        String lastMessage,
        LocalDateTime lastMessageAt,
        int unreadCount,
        LocalDateTime createdAt) {
}
