package com.flashmall.search.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SearchRecordRequest(
        @NotBlank(message = "请输入搜索关键词")
        @Size(max = 50, message = "搜索关键词不能超过 50 个字符，请精简一下")
        String keyword) {
}
