package com.flashmall.shop.dto;

import jakarta.validation.constraints.Size;

public record SellerShopSettingsRequest(
        @Size(max = 255, message = "退货地址不能超过 255 个字符")
        String returnAddress) {
}
