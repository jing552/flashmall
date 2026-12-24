package com.flashmall.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record OrderItemRequest(
        @NotNull(message = "商品不能为空") Long productId,
        @NotNull(message = "数量不能为空")
        @Min(value = 1, message = "数量不能小于 1")
        @Max(value = 9999, message = "数量不能超过 9999")
        Integer quantity) {
}
