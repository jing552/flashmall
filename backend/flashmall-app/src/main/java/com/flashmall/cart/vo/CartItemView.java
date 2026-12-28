package com.flashmall.cart.vo;

import java.math.BigDecimal;

public record CartItemView(
        Long id,
        Long productId,
        Long skuId,
        Long shopId,
        String shopName,
        String name,
        String skuName,
        String imageUrl,
        BigDecimal price,
        int stock,
        int quantity,
        BigDecimal subtotal,
        boolean onSale,
        boolean stockEnough) {
}
