package com.flashmall.order.mq;

import java.math.BigDecimal;

public record OrderCreateItem(
        Long productId,
        Long skuId,
        String productName,
        String skuName,
        String imageUrl,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal subtotal,
        Long shopId,
        String shopName) {
}
