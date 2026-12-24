package com.flashmall.product.enums;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.util.Locale;

public enum ProductStatus {
    ON_SALE,
    OFF_SHELF;

    public static ProductStatus parse(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "商品状态不能为空");
        }
        try {
            return ProductStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的商品状态: " + value);
        }
    }
}
