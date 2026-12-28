package com.flashmall.coupon.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ShopCouponSelectionRequest(
        @NotNull(message = "请选择优惠券所属店铺") Long shopId,
        @Size(max = 3, message = "每单最多叠加使用 3 张可叠加优惠券，请减少选择")
        List<@NotNull(message = "优惠券不能为空") Long> userCouponIds) {
}
