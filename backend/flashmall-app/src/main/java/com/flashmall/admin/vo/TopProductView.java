package com.flashmall.admin.vo;

import java.math.BigDecimal;

public record TopProductView(
        Long productId,
        String name,
        BigDecimal price,
        int salesCount,
        int stock,
        String status) {
}
