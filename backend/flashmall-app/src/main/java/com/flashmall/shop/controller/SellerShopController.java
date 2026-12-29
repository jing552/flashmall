package com.flashmall.shop.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.shop.dto.SellerShopSettingsRequest;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.service.ShopService;
import com.flashmall.shop.vo.SellerShopSettingsView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller/shop")
public class SellerShopController {

    private final ShopService shopService;

    public SellerShopController(ShopService shopService) {
        this.shopService = shopService;
    }

    @GetMapping
    public ApiResponse<SellerShopSettingsView> settings(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        Shop shop = shopService.requireShopBySellerId(currentUser.id());
        return ApiResponse.ok(new SellerShopSettingsView(shop.getId(), shop.getName(),
                shop.getReturnAddress() == null ? "" : shop.getReturnAddress()));
    }

    @PutMapping
    public ApiResponse<SellerShopSettingsView> update(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody SellerShopSettingsRequest request) {
        Shop shop = shopService.updateReturnAddress(currentUser.id(), request.returnAddress());
        return ApiResponse.ok(new SellerShopSettingsView(shop.getId(), shop.getName(),
                shop.getReturnAddress() == null ? "" : shop.getReturnAddress()));
    }
}
