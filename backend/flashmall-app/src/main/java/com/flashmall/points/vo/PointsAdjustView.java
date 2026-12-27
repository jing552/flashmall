package com.flashmall.points.vo;

public record PointsAdjustView(
        String username,
        int changeAmount,
        int balance,
        int totalEarned,
        int totalSpent) {
}
