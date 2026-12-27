package com.flashmall.points.vo;

import java.time.LocalDateTime;

public record PointsLedgerView(
        Long id,
        int changeAmount,
        int balanceAfter,
        String bizType,
        String description,
        LocalDateTime createdAt) {
}
