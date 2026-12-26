package com.flashmall.user.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank(message = "账号或手机号不能为空") String username,
        @NotBlank(message = "密码不能为空") String password) {
}
