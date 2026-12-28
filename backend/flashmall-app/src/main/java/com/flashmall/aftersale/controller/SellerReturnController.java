package com.flashmall.aftersale.controller;

import com.flashmall.aftersale.dto.RejectReturnRequest;
import com.flashmall.aftersale.service.OrderReturnService;
import com.flashmall.aftersale.vo.OrderReturnView;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.shop.service.ShopService;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
@RequestMapping("/api/seller/returns")
public class SellerReturnController {

    private final OrderReturnService orderReturnService;
    private final ShopService shopService;

    public SellerReturnController(OrderReturnService orderReturnService, ShopService shopService) {
        this.orderReturnService = orderReturnService;
        this.shopService = shopService;
    }

    @GetMapping
    public ApiResponse<PageResult<OrderReturnView>> page(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(orderReturnService.pageForShop(shopId, page, size, status, keyword));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderReturnView> detail(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                               @PathVariable Long id) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(orderReturnService.getForShop(shopId, id));
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<OrderReturnView> approve(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                @PathVariable Long id) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(orderReturnService.approve(shopId, id));
    }

    @PostMapping("/{id}/reject")
    public ApiResponse<OrderReturnView> reject(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                               @PathVariable Long id,
                                               @Valid @RequestBody RejectReturnRequest request) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(orderReturnService.reject(shopId, id, request));
    }

    @PostMapping("/{id}/receive")
    public ApiResponse<OrderReturnView> receive(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                @PathVariable Long id) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(orderReturnService.receive(shopId, id));
    }
}
