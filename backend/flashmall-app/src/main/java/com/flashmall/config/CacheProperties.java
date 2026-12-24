package com.flashmall.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.cache")
public record CacheProperties(
        Duration productDetailTtl,
        Duration productListTtl,
        Duration categoryTtl,
        Duration nullTtl,
        Duration jitter,
        Boolean localEnabled,
        Duration localTtl,
        Integer localMaxSize,
        Duration versionCacheTtl) {

    public CacheProperties {
        if (productDetailTtl == null) {
            productDetailTtl = Duration.ofMinutes(10);
        }
        if (productListTtl == null) {
            productListTtl = Duration.ofMinutes(5);
        }
        if (categoryTtl == null) {
            categoryTtl = Duration.ofMinutes(10);
        }
        if (nullTtl == null) {
            nullTtl = Duration.ofSeconds(10);
        }
        if (jitter == null) {
            jitter = Duration.ofSeconds(30);
        }
        if (localEnabled == null) {
            localEnabled = true;
        }
        if (localTtl == null) {
            localTtl = Duration.ofSeconds(60);
        }
        if (localMaxSize == null) {
            localMaxSize = 10_000;
        }
        if (versionCacheTtl == null) {
            versionCacheTtl = Duration.ofMillis(200);
        }
    }

    public boolean isLocalEnabled() {
        return Boolean.TRUE.equals(localEnabled);
    }
}
