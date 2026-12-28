package com.flashmall.order.vo;

import java.math.BigDecimal;

public record OrderItemView(
        Long id,
        Long productId,
        Long skuId,
        String productName,
        String skuName,
        String imageUrl,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal subtotal,
        boolean reviewed,
        Long subOrderId,
        String subOrderNo,
        Long shopId,
        String shopName,
        String subOrderStatus,
        int refundedQuantity,
        int returnableQuantity) {
}
