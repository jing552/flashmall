package com.flashmall.points.vo;

public record PointsOverviewView(
        int balance,
        int totalEarned,
        int totalSpent,
        int orderPointsPerYuan,
        PointsCheckinOverviewView checkin,
        PointsGameOverviewView game) {
}
