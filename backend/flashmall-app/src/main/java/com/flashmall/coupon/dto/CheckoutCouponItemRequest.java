package com.flashmall.coupon.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record CheckoutCouponItemRequest(
        @NotNull(message = "请选择商品") Long productId,
        Long skuId,
        @NotNull(message = "请填写购买数量")
        @Min(value = 1, message = "请至少购买 1 件")
        @Max(value = 9999, message = "购买数量过多，请减少后再试")
        Integer quantity) {
}
