package com.flashmall.aipoc;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "poc.deepseek")
public record DeepSeekProperties(String baseUrl, String apiKey, String model) {
}
