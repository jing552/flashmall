package com.flashmall.aftersale.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReturnReasonRequest(
        @NotBlank(message = "请填写退货原因")
        @Size(max = 100, message = "退货原因不能超过 100 个字符")
        String label,
        @Min(value = 0, message = "排序值不能小于 0")
        Integer sortOrder,
        Boolean enabled) {
}
