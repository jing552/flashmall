package com.flashmall.points.vo;

import java.util.List;

public record PointsCheckinOverviewView(
        boolean checkedToday,
        int streakDays,
        int cycleDay,
        int todayPoints,
        List<Integer> rewards) {
}
