package com.flashmall.chat.dto;

import jakarta.validation.constraints.NotNull;

public record StartConversationRequest(
        @NotNull(message = "商品不能为空")
        Long productId) {
}
