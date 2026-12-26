package com.flashmall.seckill.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AdminSeckillView(
        Long id,
        String name,
        Long productId,
        String productName,
        String productImage,
        Long skuId,
        String skuName,
        BigDecimal productPrice,
        BigDecimal seckillPrice,
        Integer totalQuantity,
        Integer claimedCount,
        Integer perUserLimit,
        LocalDateTime startTime,
        LocalDateTime endTime,
        String description,
        String status,
        String phase,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
