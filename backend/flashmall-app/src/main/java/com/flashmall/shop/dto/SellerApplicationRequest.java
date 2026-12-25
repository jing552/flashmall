package com.flashmall.shop.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SellerApplicationRequest(
        @NotBlank(message = "请填写店铺名称")
        @Size(max = 50, message = "店铺名称不能超过 50 个字符，请精简一下")
        String shopName,
        @Size(max = 255, message = "店铺简介不能超过 255 个字符，请精简一下")
        String description) {
}
