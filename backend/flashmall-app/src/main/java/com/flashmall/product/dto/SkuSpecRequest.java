package com.flashmall.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SkuSpecRequest(
        @NotBlank(message = "请填写规格名称")
        @Size(max = 20, message = "规格名称不能超过 20 个字符，请精简一下")
        String name,
        @NotBlank(message = "请填写规格值")
        @Size(max = 40, message = "规格值不能超过 40 个字符，请精简一下")
        String value) {
}
