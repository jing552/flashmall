package com.flashmall.points.vo;

import java.util.List;

public record PointsRulesView(
        int orderPointsPerYuan,
        List<Integer> checkinRewards,
        List<Integer> gameRewards,
        int gameDailyLimit) {
}
