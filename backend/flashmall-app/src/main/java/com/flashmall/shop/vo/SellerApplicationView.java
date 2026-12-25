package com.flashmall.shop.vo;

import java.time.LocalDateTime;

public record SellerApplicationView(
        Long id,
        Long userId,
        String username,
        String nickname,
        String shopName,
        String description,
        String status,
        String reviewRemark,
        Long reviewedBy,
        LocalDateTime reviewedAt,
        LocalDateTime createdAt) {
}
