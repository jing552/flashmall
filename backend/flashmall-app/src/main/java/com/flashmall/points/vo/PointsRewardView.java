package com.flashmall.points.vo;

public record PointsRewardView(
        Long id,
        String name,
        String rewardType,
        String description,
        String imageUrl,
        int pointsCost,
        int perUserLimit,
        int userRedeemedCount,
        boolean available,
        boolean limitReached) {
}
