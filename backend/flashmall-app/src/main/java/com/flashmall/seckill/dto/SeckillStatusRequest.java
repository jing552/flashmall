package com.flashmall.seckill.dto;

import jakarta.validation.constraints.NotBlank;

public record SeckillStatusRequest(
        @NotBlank(message = "请选择活动状态")
        String status) {
}
