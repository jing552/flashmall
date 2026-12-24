package com.flashmall.cart.vo;

import java.math.BigDecimal;

public record CartItemView(
        Long id,
        Long productId,
        String name,
        String imageUrl,
        BigDecimal price,
        int stock,
        int quantity,
        BigDecimal subtotal,
        boolean onSale,
        boolean stockEnough) {
}
