package com.flashmall.seckill.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record SeckillSaveRequest(
        @NotBlank(message = "请填写秒杀活动名称")
        @Size(max = 100, message = "活动名称不能超过 100 个字符，请精简一下")
        String name,
        @NotNull(message = "请选择秒杀商品")
        Long productId,
        Long skuId,
        @NotNull(message = "请填写秒杀价")
        @DecimalMin(value = "0.01", message = "秒杀价必须大于 0")
        @Digits(integer = 8, fraction = 2, message = "秒杀价最多 8 位整数、2 位小数")
        BigDecimal seckillPrice,
        @NotNull(message = "请填写秒杀数量")
        @Min(value = 1, message = "秒杀数量至少为 1")
        @Max(value = 100000, message = "秒杀数量不能超过 100000")
        Integer totalQuantity,
        @NotNull(message = "请填写每人限购数量")
        @Min(value = 1, message = "每人限购数量至少为 1")
        @Max(value = 100, message = "每人限购数量不能超过 100")
        Integer perUserLimit,
        @NotNull(message = "请选择活动开始时间")
        LocalDateTime startTime,
        @NotNull(message = "请选择活动结束时间")
        LocalDateTime endTime,
        @Size(max = 255, message = "活动说明不能超过 255 个字符，请精简一下")
        String description) {
}
