package com.flashmall.aftersale.enums;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.util.Locale;

public enum OrderReturnType {
    RETURN_REFUND,
    REFUND_ONLY;

    public static OrderReturnType parseOrDefault(String value) {
        if (value == null || value.isBlank()) {
            return RETURN_REFUND;
        }
        try {
            return OrderReturnType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的售后类型: " + value);
        }
    }

    public static boolean isRefundOnly(String value) {
        return REFUND_ONLY.name().equals(value);
    }
}
