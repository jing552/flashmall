package com.flashmall.seckill.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record SeckillActivityView(
        Long id,
        String name,
        Long productId,
        String productName,
        String productImage,
        Long skuId,
        String skuName,
        Long shopId,
        String shopName,
        BigDecimal productPrice,
        BigDecimal seckillPrice,
        int perUserLimit,
        LocalDateTime startTime,
        LocalDateTime endTime,
        String description,
        String status) {
}
