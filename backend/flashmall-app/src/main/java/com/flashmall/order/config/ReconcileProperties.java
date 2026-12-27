package com.flashmall.order.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.reconcile")
public record ReconcileProperties(
        Boolean enabled,
        Duration staleAfter,
        Integer batchSize,
        Long fixedDelayMs,
        Long initialDelayMs) {

    public ReconcileProperties {
        if (enabled == null) {
            enabled = true;
        }
        if (staleAfter == null) {
            staleAfter = Duration.ofMinutes(30);
        }
        if (batchSize == null) {
            batchSize = 100;
        }
        if (fixedDelayMs == null) {
            fixedDelayMs = 300_000L;
        }
        if (initialDelayMs == null) {
            initialDelayMs = 60_000L;
        }
    }
}
