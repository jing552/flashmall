package com.flashmall.shop.vo;

public record ShopPublicView(
        Long id,
        String name,
        String description,
        int productCount) {
}
