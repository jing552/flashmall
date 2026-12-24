package com.flashmall.order.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.order")
public record OrderProperties(
        Duration paymentTimeout,
        Duration idempotencyTtl,
        Duration submissionTtl,
        Integer createConcurrency,
        Integer createBatchSize,
        Duration createBatchTimeout,
        Duration publishConfirmTimeout) {

    public OrderProperties {
        if (paymentTimeout == null) {
            paymentTimeout = Duration.ofMinutes(30);
        }
        if (idempotencyTtl == null) {
            idempotencyTtl = Duration.ofHours(24);
        }
        if (submissionTtl == null) {
            submissionTtl = Duration.ofMinutes(30);
        }
        if (createConcurrency == null) {
            createConcurrency = 8;
        }
        if (createBatchSize == null) {
            createBatchSize = 20;
        }
        if (createBatchTimeout == null) {
            createBatchTimeout = Duration.ofMillis(50);
        }
        if (publishConfirmTimeout == null) {
            publishConfirmTimeout = Duration.ofSeconds(3);
        }
    }
}
