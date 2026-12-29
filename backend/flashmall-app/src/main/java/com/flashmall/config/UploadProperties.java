package com.flashmall.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashmall.upload")
public record UploadProperties(String dir, Long maxSizeBytes) {

    public UploadProperties {
        if (dir == null || dir.isBlank()) {
            dir = "./uploads";
        }
        if (maxSizeBytes == null || maxSizeBytes <= 0) {
            maxSizeBytes = 5L * 1024 * 1024;
        }
    }
}
