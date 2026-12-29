package com.flashmall.aftersale.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.returns")
public record ReturnProperties(
        Boolean enabled,
        Duration reviewTimeout,
        Duration receiveTimeout,
        Long fixedDelayMs,
        Long initialDelayMs) {

    public ReturnProperties {
        if (enabled == null) {
            enabled = true;
        }
        if (reviewTimeout == null) {
            reviewTimeout = Duration.ofDays(7);
        }
        if (receiveTimeout == null) {
            receiveTimeout = Duration.ofDays(7);
        }
        if (fixedDelayMs == null || fixedDelayMs <= 0) {
            fixedDelayMs = 600_000L;
        }
        if (initialDelayMs == null || initialDelayMs < 0) {
            initialDelayMs = 60_000L;
        }
    }
}
