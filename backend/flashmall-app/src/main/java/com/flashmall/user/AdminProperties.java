package com.flashmall.user;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.admin")
public record AdminProperties(String username, String password, String nickname) {
}
