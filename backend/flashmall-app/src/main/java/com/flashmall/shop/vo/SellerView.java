package com.flashmall.shop.vo;

import java.time.LocalDateTime;

public record SellerView(
        Long userId,
        String username,
        String nickname,
        Long shopId,
        String shopName,
        String description,
        String status,
        long productCount,
        LocalDateTime createdAt) {
}
