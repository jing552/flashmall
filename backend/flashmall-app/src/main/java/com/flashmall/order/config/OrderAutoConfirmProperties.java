package com.flashmall.order.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.order")
public record OrderAutoConfirmProperties(
        Boolean autoConfirmEnabled,
        Duration autoConfirmTimeout,
        Long autoConfirmFixedDelayMs,
        Long autoConfirmInitialDelayMs) {

    public OrderAutoConfirmProperties {
        if (autoConfirmEnabled == null) {
            autoConfirmEnabled = true;
        }
        if (autoConfirmTimeout == null) {
            autoConfirmTimeout = Duration.ofDays(7);
        }
        if (autoConfirmFixedDelayMs == null || autoConfirmFixedDelayMs <= 0) {
            autoConfirmFixedDelayMs = 600_000L;
        }
        if (autoConfirmInitialDelayMs == null || autoConfirmInitialDelayMs < 0) {
            autoConfirmInitialDelayMs = 60_000L;
        }
    }
}
