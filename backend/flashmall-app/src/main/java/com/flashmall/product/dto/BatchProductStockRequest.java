package com.flashmall.product.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record BatchProductStockRequest(
        @NotEmpty(message = "请选择要操作的商品")
        @Size(max = 100, message = "一次最多选择 100 个商品")
        List<Long> ids,
        @NotBlank(message = "请选择库存调整方式")
        String mode,
        @NotNull(message = "请填写库存调整数值")
        @Min(value = 0, message = "库存调整数值不能小于 0")
        @Max(value = 99999999, message = "库存调整数值不能超过 99999999")
        Integer value) {
}
