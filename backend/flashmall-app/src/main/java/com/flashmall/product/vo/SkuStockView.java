package com.flashmall.product.vo;

public record SkuStockView(Long productId, Long skuId, int stock, int totalStock) {
}
