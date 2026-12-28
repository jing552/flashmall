package com.flashmall.coupon.vo;

import java.math.BigDecimal;
import java.util.List;

public record CheckoutShopCouponGroupView(
        Long shopId,
        String shopName,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal payableAmount,
        List<CheckoutCouponView> coupons,
        List<CheckoutCouponApplyView> appliedCoupons,
        List<Long> selectedUserCouponIds) {
}
