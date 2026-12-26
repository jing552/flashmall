package com.flashmall.product.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ProductView(
        Long id,
        Long categoryId,
        String categoryName,
        Long shopId,
        String shopName,
        String name,
        String description,
        String imageUrl,
        BigDecimal price,
        int stock,
        int salesCount,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<ProductSkuView> skus) {
}
