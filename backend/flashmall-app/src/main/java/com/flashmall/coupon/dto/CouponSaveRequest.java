package com.flashmall.coupon.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CouponSaveRequest(
        @NotBlank(message = "请填写优惠券名称")
        @Size(max = 100, message = "优惠券名称不能超过 100 个字符，请精简一下")
        String name,
        @NotNull(message = "请填写使用门槛")
        @DecimalMin(value = "0.00", message = "使用门槛不能小于 0")
        @Digits(integer = 8, fraction = 2, message = "使用门槛最多 8 位整数、2 位小数")
        BigDecimal thresholdAmount,
        @NotNull(message = "请填写优惠金额")
        @DecimalMin(value = "0.01", message = "优惠金额必须大于 0")
        @Digits(integer = 8, fraction = 2, message = "优惠金额最多 8 位整数、2 位小数")
        BigDecimal discountAmount,
        String scopeType,
        Long scopeId,
        Boolean stackable,
        Boolean excludeSeckill,
        @NotNull(message = "请填写发行数量")
        @Min(value = 1, message = "发行数量至少为 1")
        @Max(value = 1000000, message = "发行数量不能超过 1000000")
        Integer totalQuantity,
        @NotNull(message = "请选择领取开始时间")
        LocalDateTime claimStart,
        @NotNull(message = "请选择领取结束时间")
        LocalDateTime claimEnd,
        @NotNull(message = "请选择使用开始时间")
        LocalDateTime validStart,
        @NotNull(message = "请选择使用结束时间")
        LocalDateTime validEnd,
        @Size(max = 255, message = "优惠券说明不能超过 255 个字符，请精简一下")
        String description) {
}
