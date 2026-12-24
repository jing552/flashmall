package com.flashmall.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.rate-limit")
public record RateLimitProperties(
        Boolean enabled,
        Integer authPerMinute,
        Integer orderPerMinute,
        Duration window) {

    public RateLimitProperties {
        if (enabled == null) {
            enabled = true;
        }
        if (authPerMinute == null) {
            authPerMinute = 60;
        }
        if (orderPerMinute == null) {
            orderPerMinute = 60;
        }
        if (window == null) {
            window = Duration.ofMinutes(1);
        }
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }

    public long windowMillis() {
        return Math.max(1000L, window.toMillis());
    }
}
