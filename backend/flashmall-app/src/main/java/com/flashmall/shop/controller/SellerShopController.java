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
        return ApiResponse.ok(toView(shop));
    }

    @PutMapping
    public ApiResponse<SellerShopSettingsView> update(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody SellerShopSettingsRequest request) {
        Shop shop = shopService.updateSettings(currentUser.id(), request);
        return ApiResponse.ok(toView(shop));
    }

    private static SellerShopSettingsView toView(Shop shop) {
        return new SellerShopSettingsView(
                shop.getId(),
                shop.getName(),
                shop.getLogoUrl() == null ? "" : shop.getLogoUrl(),
                shop.getDescription() == null ? "" : shop.getDescription(),
                shop.getAnnouncement() == null ? "" : shop.getAnnouncement(),
                shop.getReturnAddress() == null ? "" : shop.getReturnAddress(),
                shop.getLowStockThreshold() == null ? 10 : shop.getLowStockThreshold());
    }
}
