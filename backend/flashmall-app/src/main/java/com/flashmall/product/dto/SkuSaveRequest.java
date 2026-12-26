package com.flashmall.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

public record SkuSaveRequest(
        @Size(max = 5, message = "单个规格最多包含 5 个属性，请精简一下")
        @Valid
        List<SkuSpecRequest> specs,
        @NotNull(message = "请填写规格价格")
        @DecimalMin(value = "0.01", message = "规格价格必须大于 0")
        @Digits(integer = 8, fraction = 2, message = "规格价格最多 8 位整数、2 位小数")
        BigDecimal price,
        @NotNull(message = "请填写规格库存")
        @Min(value = 0, message = "规格库存不能小于 0")
        @Max(value = 99999999, message = "规格库存超出范围")
        Integer stock,
        @Size(max = 500, message = "规格图片地址不能超过 500 个字符")
        String imageUrl) {
}
