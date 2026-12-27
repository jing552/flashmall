package com.flashmall.points.vo;

import java.util.List;

public record PointsGameOverviewView(
        int dailyLimit,
        int playedToday,
        int remaining,
        List<Integer> rewards) {
}
