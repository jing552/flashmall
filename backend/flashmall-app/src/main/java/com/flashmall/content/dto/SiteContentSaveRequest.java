package com.flashmall.content.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public record SiteContentSaveRequest(
        @NotBlank(message = "内容类型不能为空")
        String type,
        @NotBlank(message = "标题不能为空")
        @Size(max = 100, message = "标题不能超过 100 个字符")
        String title,
        @Size(max = 150, message = "副标题不能超过 150 个字符")
        String subtitle,
        @Size(max = 2000, message = "内容不能超过 2000 个字符")
        String content,
        @Size(max = 500, message = "图片地址不能超过 500 个字符")
        String imageUrl,
        @Size(max = 255, message = "链接地址不能超过 255 个字符")
        String linkUrl,
        @Size(max = 30, message = "链接文字不能超过 30 个字符")
        String linkText,
        @Min(value = 0, message = "排序值不能小于 0")
        @Max(value = 9999, message = "排序值不能超过 9999")
        Integer sortOrder,
        Boolean enabled,
        LocalDateTime startAt,
        LocalDateTime endAt) {
}
