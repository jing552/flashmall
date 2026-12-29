package com.flashmall.favorite.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record FavoriteView(
        Long id,
        Long productId,
        String name,
        String categoryName,
        String imageUrl,
        BigDecimal price,
        int stock,
        int skuCount,
        int salesCount,
        boolean onSale,
        LocalDateTime createdAt) {
}
