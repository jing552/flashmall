package com.flashmall.shop.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SellerCreateRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 30, message = "用户名长度需为 3-30 个字符")
        @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "用户名只能包含字母、数字和下划线")
        String username,
        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度需为 6-64 个字符")
        String password,
        @Size(max = 50, message = "昵称不能超过 50 个字符")
        String nickname,
        @NotBlank(message = "店铺名称不能为空")
        @Size(max = 50, message = "店铺名称不能超过 50 个字符")
        String shopName,
        @Size(max = 255, message = "店铺简介不能超过 255 个字符")
        String description) {
}
