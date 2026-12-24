package com.flashmall.order.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.order")
public record OrderProperties(Duration paymentTimeout) {
}
