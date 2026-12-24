package com.flashmall.order.mq;

import java.math.BigDecimal;

public record OrderCreateItem(
        Long productId,
        String productName,
        String imageUrl,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal subtotal) {
}
