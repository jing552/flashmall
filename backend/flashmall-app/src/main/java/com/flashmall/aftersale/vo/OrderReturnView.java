package com.flashmall.aftersale.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderReturnView(
        Long id,
        String returnNo,
        Long orderId,
        String orderNo,
        Long subOrderId,
        String subOrderNo,
        Long shopId,
        String shopName,
        Long userId,
        String username,
        Long orderItemId,
        Long productId,
        Long skuId,
        String productName,
        String skuName,
        String imageUrl,
        int orderQuantity,
        int quantity,
        BigDecimal refundAmount,
        String status,
        String returnType,
        String returnAddress,
        boolean autoClosed,
        String reason,
        String description,
        List<String> evidenceImages,
        String rejectReason,
        String returnLogisticsCompany,
        String returnLogisticsNo,
        int pointsDeducted,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        LocalDateTime reviewedAt,
        LocalDateTime rejectedAt,
        LocalDateTime returnedAt,
        LocalDateTime completedAt,
        LocalDateTime cancelledAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
