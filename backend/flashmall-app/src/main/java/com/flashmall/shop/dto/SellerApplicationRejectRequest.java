package com.flashmall.shop.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SellerApplicationRejectRequest(
        @NotBlank(message = "请填写驳回原因")
        @Size(max = 255, message = "驳回原因不能超过 255 个字符，请精简一下")
        String reviewRemark) {
}
