package com.flashmall.order.vo;

import java.math.BigDecimal;

public record SellerOrderItemView(
        Long id,
        Long productId,
        Long skuId,
        String productName,
        String skuName,
        String imageUrl,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal subtotal,
        int refundedQuantity,
        int shippableQuantity) {
}
