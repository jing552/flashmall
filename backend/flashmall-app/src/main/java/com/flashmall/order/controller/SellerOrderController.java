package com.flashmall.order.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.order.dto.ShipOrderRequest;
import com.flashmall.order.service.SellerOrderService;
import com.flashmall.order.vo.SellerOrderStatsView;
import com.flashmall.order.vo.SellerOrderView;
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
@RequestMapping("/api/seller/orders")
public class SellerOrderController {

    private final SellerOrderService sellerOrderService;
    private final ShopService shopService;

    public SellerOrderController(SellerOrderService sellerOrderService, ShopService shopService) {
        this.sellerOrderService = sellerOrderService;
        this.shopService = shopService;
    }

    @GetMapping
    public ApiResponse<PageResult<SellerOrderView>> page(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(sellerOrderService.pageForShop(shopId, page, size, status, keyword));
    }

    @GetMapping("/stats")
    public ApiResponse<SellerOrderStatsView> stats(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(sellerOrderService.statsForShop(shopId));
    }

    @GetMapping("/export")
    public ApiResponse<java.util.Map<String, String>> export(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(sellerOrderService.exportForShop(shopId, status, keyword));
    }

    @PostMapping("/{id}/ship")
    public ApiResponse<SellerOrderView> ship(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                             @PathVariable Long id,
                                             @Valid @RequestBody(required = false) ShipOrderRequest request) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(sellerOrderService.ship(shopId, id,
                request == null ? "" : request.logisticsCompany(),
                request == null ? "" : request.logisticsNo()));
    }
}
