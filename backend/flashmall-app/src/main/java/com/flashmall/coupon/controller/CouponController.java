package com.flashmall.coupon.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.coupon.dto.CheckoutCouponPreviewRequest;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.coupon.vo.CheckoutCouponPreviewView;
import com.flashmall.coupon.vo.CheckoutCouponView;
import com.flashmall.coupon.vo.CouponView;
import com.flashmall.coupon.vo.UserCouponView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/coupons")
public class CouponController {

    private final CouponService couponService;

    public CouponController(CouponService couponService) {
        this.couponService = couponService;
    }

    @GetMapping
    public ApiResponse<List<CouponView>> campaign(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(couponService.listCampaign(currentUser == null ? null : currentUser.id()));
    }

    @PostMapping("/{id}/claim")
    public ApiResponse<UserCouponView> claim(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id) {
        return ApiResponse.ok(couponService.claim(currentUser.id(), id));
    }

    @GetMapping("/mine")
    public ApiResponse<List<UserCouponView>> mine(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(couponService.myCoupons(currentUser.id()));
    }

    @GetMapping("/checkout")
    public ApiResponse<List<CheckoutCouponView>> checkout(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam
            @DecimalMin(value = "0.00", message = "订单金额不能小于 0") BigDecimal amount) {
        return ApiResponse.ok(couponService.checkoutCoupons(currentUser.id(), amount));
    }

    @PostMapping("/checkout/preview")
    public ApiResponse<CheckoutCouponPreviewView> preview(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody CheckoutCouponPreviewRequest request) {
        return ApiResponse.ok(couponService.previewCheckout(currentUser.id(), request));
    }
}
