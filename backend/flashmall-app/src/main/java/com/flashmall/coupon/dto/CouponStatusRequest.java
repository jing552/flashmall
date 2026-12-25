package com.flashmall.coupon.dto;

import jakarta.validation.constraints.NotBlank;

public record CouponStatusRequest(
        @NotBlank(message = "请选择优惠券状态")
        String status) {
}
