package com.flashmall.user;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.auth")
public record AuthProperties(String mockSmsCode, Duration smsCodeTtl, Duration smsResendInterval) {

    public AuthProperties {
        if (mockSmsCode == null || mockSmsCode.isBlank()) {
            mockSmsCode = "111111";
        }
        if (smsCodeTtl == null) {
            smsCodeTtl = Duration.ofMinutes(5);
        }
        if (smsResendInterval == null) {
            smsResendInterval = Duration.ofSeconds(60);
        }
    }
}
