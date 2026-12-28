package com.flashmall.aftersale.enums;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.util.Locale;

public enum OrderReturnStatus {
    PENDING_REVIEW,
    APPROVED,
    RETURNING,
    COMPLETED,
    REJECTED,
    CANCELLED;

    public static OrderReturnStatus parse(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "退货状态不能为空");
        }
        try {
            return OrderReturnStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的退货状态: " + value);
        }
    }
}
