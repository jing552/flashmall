package com.flashmall.points.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PointsRewardSaveRequest(
        @NotBlank(message = "请填写奖励名称")
        @Size(max = 100, message = "奖励名称不能超过 100 个字符，请精简一下") String name,
        @NotBlank(message = "请选择奖励类型") String rewardType,
        Long couponId,
        Long productId,
        @Size(max = 255, message = "奖励说明不能超过 255 个字符，请精简一下") String description,
        @NotNull(message = "请填写所需积分")
        @Min(value = 1, message = "所需积分必须大于 0")
        @Max(value = 1000000, message = "所需积分不能超过 1000000") Integer pointsCost,
        @NotNull(message = "请填写兑换库存")
        @Min(value = 0, message = "兑换库存不能小于 0")
        @Max(value = 1000000, message = "兑换库存不能超过 1000000") Integer stock,
        @NotNull(message = "请填写周期兑换次数")
        @Min(value = 1, message = "周期兑换次数至少为 1")
        @Max(value = 100, message = "周期兑换次数不能超过 100") Integer perUserLimit,
        String limitPeriod,
        @NotNull(message = "请填写排序值")
        @Min(value = 0, message = "排序值不能小于 0")
        @Max(value = 9999, message = "排序值不能超过 9999") Integer sortOrder) {
}
