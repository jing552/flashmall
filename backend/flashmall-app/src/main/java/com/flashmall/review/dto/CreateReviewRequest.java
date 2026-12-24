package com.flashmall.review.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateReviewRequest(
        @NotNull(message = "评分不能为空")
        @Min(value = 1, message = "评分需在 1-5 之间")
        @Max(value = 5, message = "评分需在 1-5 之间")
        Integer rating,
        @NotBlank(message = "评价内容不能为空")
        @Size(max = 500, message = "评价内容不能超过 500 个字符")
        String content) {
}
