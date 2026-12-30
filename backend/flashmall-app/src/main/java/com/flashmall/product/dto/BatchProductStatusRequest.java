package com.flashmall.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record BatchProductStatusRequest(
        @NotEmpty(message = "请选择要操作的商品")
        @Size(max = 100, message = "一次最多选择 100 个商品")
        List<Long> ids,
        @NotBlank(message = "请选择商品状态")
        String status) {
}
