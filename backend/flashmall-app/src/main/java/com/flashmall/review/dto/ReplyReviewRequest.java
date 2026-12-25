package com.flashmall.review.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReplyReviewRequest(
        @NotBlank(message = "回复内容不能为空")
        @Size(max = 500, message = "回复内容不能超过 500 个字符")
        String content) {
}
