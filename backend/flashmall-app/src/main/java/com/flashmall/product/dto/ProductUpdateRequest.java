package com.flashmall.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

public record ProductUpdateRequest(
        @NotNull(message = "分类不能为空") Long categoryId,
        @NotBlank(message = "商品名称不能为空")
        @Size(max = 120, message = "商品名称不能超过 120 个字符")
        String name,
        @Size(max = 2000, message = "商品描述不能超过 2000 个字符")
        String description,
        @Size(max = 500, message = "图片地址不能超过 500 个字符")
        String imageUrl,
        @NotNull(message = "价格不能为空")
        @DecimalMin(value = "0.01", message = "价格必须大于 0")
        @Digits(integer = 8, fraction = 2, message = "价格最多 8 位整数、2 位小数")
        BigDecimal price,
        @Size(max = 50, message = "每个商品最多设置 50 个规格，请精简一下")
        @Valid
        List<SkuSaveRequest> skus) {
}
