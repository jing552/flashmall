package com.flashmall.shop.vo;

public record SellerShopSettingsView(
        Long shopId,
        String shopName,
        String logoUrl,
        String description,
        String announcement,
        String returnAddress,
        int lowStockThreshold) {
}
