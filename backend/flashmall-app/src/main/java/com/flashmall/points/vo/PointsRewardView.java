package com.flashmall.points.vo;

public record PointsRewardView(
        Long id,
        String name,
        String rewardType,
        String description,
        String imageUrl,
        int pointsCost,
        int perUserLimit,
        String limitPeriod,
        int userRedeemedCount,
        int periodRedeemedCount,
        boolean available,
        boolean limitReached) {
}
