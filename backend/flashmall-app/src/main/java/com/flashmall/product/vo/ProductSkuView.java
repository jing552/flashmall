package com.flashmall.product.vo;

import java.math.BigDecimal;
import java.util.List;

public record ProductSkuView(
        Long id,
        Long productId,
        List<SkuSpecView> specs,
        String specSummary,
        BigDecimal price,
        int stock,
        String imageUrl,
        boolean enabled) {
}
