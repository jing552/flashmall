package com.flashmall.aipoc;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "poc.state")
public record PocStateProperties(String database, String table) {
}
