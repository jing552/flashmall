package com.flashmall.points.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PointsAdminAdjustRequest(
        @NotBlank(message = "请填写用户账号")
        @Size(max = 30, message = "用户账号不能超过 30 个字符") String username,
        @NotNull(message = "请填写调整积分")
        Integer points,
        @NotBlank(message = "请填写调整原因")
        @Size(max = 100, message = "调整原因不能超过 100 个字符，请精简一下") String reason) {
}
