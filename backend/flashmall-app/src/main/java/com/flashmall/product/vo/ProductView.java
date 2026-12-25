package com.flashmall.product.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ProductView(
        Long id,
        Long categoryId,
        String categoryName,
        String name,
        String description,
        String imageUrl,
        BigDecimal price,
        int stock,
        int salesCount,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
