package com.flashmall.points.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.points")
public record PointsProperties(
        Integer orderPointsPerYuan,
        List<Integer> checkinRewards,
        List<Integer> gameRewards,
        Integer gameDailyLimit) {

    public PointsProperties {
        if (orderPointsPerYuan == null || orderPointsPerYuan < 0) {
            orderPointsPerYuan = 1;
        }
        if (checkinRewards == null || checkinRewards.isEmpty()
                || checkinRewards.stream().anyMatch(value -> value == null || value <= 0)) {
            checkinRewards = List.of(5, 5, 5, 5, 5, 5, 20);
        }
        if (gameRewards == null || gameRewards.isEmpty()
                || gameRewards.stream().anyMatch(value -> value == null || value <= 0)) {
            gameRewards = List.of(1, 2, 3, 4, 5, 6, 8, 10);
        }
        if (gameDailyLimit == null || gameDailyLimit < 1) {
            gameDailyLimit = 1;
        }
    }
}
