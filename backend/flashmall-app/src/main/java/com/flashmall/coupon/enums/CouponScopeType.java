package com.flashmall.coupon.enums;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.util.Locale;

public enum CouponScopeType {
    ALL,
    CATEGORY,
    PRODUCT,
    SHOP;

    public static CouponScopeType parse(String value) {
        if (value == null || value.isBlank()) {
            return ALL;
        }
        try {
            return CouponScopeType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的优惠券适用范围，请刷新后重试");
        }
    }
}
