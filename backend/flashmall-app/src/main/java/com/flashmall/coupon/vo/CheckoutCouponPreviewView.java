package com.flashmall.coupon.vo;

import java.math.BigDecimal;
import java.util.List;

public record CheckoutCouponPreviewView(
        List<CheckoutCouponView> coupons,
        List<CheckoutCouponApplyView> appliedCoupons,
        List<Long> selectedUserCouponIds,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal payableAmount,
        int maxStackable,
        List<CheckoutShopCouponGroupView> shopGroups) {
}
