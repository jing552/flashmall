package com.flashmall.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.cache")
public record CacheProperties(
        Duration productDetailTtl,
        Duration productListTtl,
        Duration categoryTtl,
        Duration nullTtl,
        Duration jitter) {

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
    }
}
