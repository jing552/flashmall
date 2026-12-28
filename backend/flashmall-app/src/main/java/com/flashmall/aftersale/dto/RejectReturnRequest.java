package com.flashmall.aftersale.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectReturnRequest(
        @NotBlank(message = "请填写拒绝原因")
        @Size(max = 200, message = "拒绝原因不能超过 200 个字符")
        String reason) {
}
