package com.flashmall.order.vo;

import java.math.BigDecimal;

public record OrderItemView(
        Long id,
        Long productId,
        String productName,
        String imageUrl,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal subtotal,
        boolean reviewed) {
}
