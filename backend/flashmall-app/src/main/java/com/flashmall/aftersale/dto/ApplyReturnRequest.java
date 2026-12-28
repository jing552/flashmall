package com.flashmall.aftersale.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ApplyReturnRequest(
        @NotNull(message = "请填写退货数量")
        @Min(value = 1, message = "退货数量至少为 1")
        @Max(value = 9999, message = "退货数量过多，请调整后再试")
        Integer quantity,
        @NotBlank(message = "请选择退货原因")
        @Size(max = 100, message = "退货原因不能超过 100 个字符")
        String reason,
        @Size(max = 500, message = "退货说明不能超过 500 个字符")
        String description) {
}
