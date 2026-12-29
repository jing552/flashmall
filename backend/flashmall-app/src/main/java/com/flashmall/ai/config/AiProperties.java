package com.flashmall.ai.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.ai")
public record AiProperties(
        Boolean enabled,
        String provider,
        String baseUrl,
        String apiKey,
        String model,
        Integer contextWindowTokens,
        Integer maxInputChars,
        Integer maxOutputTokens,
        Integer maxIters,
        Duration actionTtl,
        Long actionExpireScanMs,
        Integer rateLimitPerMinute,
        Integer dailyMessageLimit,
        Boolean summaryEnabled,
        Double compactTriggerRatio,
        Double compactTargetRatio,
        Integer compactMinTurns,
        Integer keepRecentTurns,
        Integer summaryMaxTokens,
        Duration streamIdleTimeout) {

    public AiProperties {
        if (enabled == null) {
            enabled = true;
        }
        if (provider == null || provider.isBlank()) {
            provider = "deepseek";
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://api.deepseek.com";
        }
        if (apiKey == null) {
            apiKey = "";
        }
        if (model == null || model.isBlank()) {
            model = "deepseek-chat";
        }
        if (contextWindowTokens == null) {
            contextWindowTokens = 0;
        }
        if (maxInputChars == null || maxInputChars <= 0) {
            maxInputChars = 1000;
        }
        if (maxOutputTokens == null || maxOutputTokens <= 0) {
            maxOutputTokens = 800;
        }
        if (maxIters == null || maxIters <= 0) {
            maxIters = 6;
        }
        if (actionTtl == null || actionTtl.isNegative() || actionTtl.isZero()) {
            actionTtl = Duration.ofMinutes(5);
        }
        if (actionExpireScanMs == null || actionExpireScanMs <= 0) {
            actionExpireScanMs = 30_000L;
        }
        if (rateLimitPerMinute == null || rateLimitPerMinute <= 0) {
            rateLimitPerMinute = 10;
        }
        if (dailyMessageLimit == null || dailyMessageLimit <= 0) {
            dailyMessageLimit = 200;
        }
        if (summaryEnabled == null) {
            summaryEnabled = true;
        }
        if (compactTriggerRatio == null || compactTriggerRatio <= 0 || compactTriggerRatio > 1) {
            compactTriggerRatio = 0.5;
        }
        if (compactTargetRatio == null || compactTargetRatio <= 0 || compactTargetRatio >= compactTriggerRatio) {
            compactTargetRatio = 0.4;
        }
        if (compactMinTurns == null || compactMinTurns <= 0) {
            compactMinTurns = 10;
        }
        if (keepRecentTurns == null || keepRecentTurns <= 0) {
            keepRecentTurns = 4;
        }
        if (summaryMaxTokens == null || summaryMaxTokens <= 0) {
            summaryMaxTokens = 300;
        }
        if (streamIdleTimeout == null || streamIdleTimeout.isNegative() || streamIdleTimeout.isZero()) {
            streamIdleTimeout = Duration.ofSeconds(45);
        }
    }
}
