package com.flashmall.coupon.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.coupon.dto.CouponSaveRequest;
import com.flashmall.coupon.dto.CouponStatusRequest;
import com.flashmall.coupon.service.CouponAdminService;
import com.flashmall.coupon.vo.AdminCouponView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/coupons")
public class AdminCouponController {

    private final CouponAdminService couponAdminService;

    public AdminCouponController(CouponAdminService couponAdminService) {
        this.couponAdminService = couponAdminService;
    }

    @GetMapping
    public ApiResponse<PageResult<AdminCouponView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String scopeType,
            @RequestParam(required = false) Boolean stackable) {
        return ApiResponse.ok(couponAdminService.adminPage(page, size, status, keyword, scopeType, stackable));
    }

    @PostMapping
    public ApiResponse<AdminCouponView> create(@Valid @RequestBody CouponSaveRequest request) {
        return ApiResponse.ok(couponAdminService.adminCreate(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<AdminCouponView> update(@PathVariable Long id,
                                               @Valid @RequestBody CouponSaveRequest request) {
        return ApiResponse.ok(couponAdminService.adminUpdate(id, request));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<AdminCouponView> updateStatus(@PathVariable Long id,
                                                     @Valid @RequestBody CouponStatusRequest request) {
        return ApiResponse.ok(couponAdminService.adminUpdateStatus(id, request.status()));
    }
}
