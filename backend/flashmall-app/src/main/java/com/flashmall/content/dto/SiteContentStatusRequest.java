package com.flashmall.content.dto;

import jakarta.validation.constraints.NotNull;

public record SiteContentStatusRequest(
        @NotNull(message = "启用状态不能为空")
        Boolean enabled) {
}
