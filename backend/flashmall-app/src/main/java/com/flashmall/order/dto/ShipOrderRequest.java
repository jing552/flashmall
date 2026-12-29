package com.flashmall.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ShipOrderRequest(
        @NotBlank(message = "请填写物流公司")
        @Size(max = 100, message = "物流公司不能超过 100 个字符")
        String logisticsCompany,
        @NotBlank(message = "请填写物流单号")
        @Size(max = 100, message = "物流单号不能超过 100 个字符")
        String logisticsNo) {
}
