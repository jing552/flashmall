package com.flashmall.shop;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.seller")
public record SellerProperties(String username, String password, String nickname, String shopName) {
}
