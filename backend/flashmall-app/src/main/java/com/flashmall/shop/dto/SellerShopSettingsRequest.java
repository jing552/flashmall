package com.flashmall.shop.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record SellerShopSettingsRequest(
        @Size(max = 500, message = "店铺 Logo 地址不能超过 500 个字符")
        String logoUrl,
        @Size(max = 255, message = "店铺简介不能超过 255 个字符")
        String description,
        @Size(max = 500, message = "店铺公告不能超过 500 个字符")
        String announcement,
        @Size(max = 255, message = "退货地址不能超过 255 个字符")
        String returnAddress,
        @Min(value = 0, message = "库存预警阈值不能小于 0")
        @Max(value = 9999, message = "库存预警阈值不能超过 9999")
        Integer lowStockThreshold) {
}
