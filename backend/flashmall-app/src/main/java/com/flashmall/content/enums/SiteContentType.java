package com.flashmall.content.enums;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.util.Locale;

public enum SiteContentType {
    BANNER,
    ANNOUNCEMENT,
    POPUP;

    public static SiteContentType parse(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "内容类型不能为空");
        }
        try {
            return SiteContentType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的内容类型: " + value.trim());
        }
    }
}
