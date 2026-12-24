package com.flashmall.product.dto;

import jakarta.validation.constraints.NotBlank;

public record ProductStatusRequest(
        @NotBlank(message = "商品状态不能为空") String status) {
}
