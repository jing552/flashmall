package com.flashmall.coupon.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CheckoutCouponPreviewRequest(
        @NotEmpty(message = "结算商品不能为空")
        @Size(max = 50, message = "单次结算商品种类不能超过 50")
        @Valid
        List<CheckoutCouponItemRequest> items,
        Long seckillId,
        @Size(max = 3, message = "每单最多叠加使用 3 张可叠加优惠券，请减少选择")
        List<@NotNull(message = "优惠券不能为空") Long> selectedUserCouponIds,
        @Valid
        List<ShopCouponSelectionRequest> shopCoupons) {
}
