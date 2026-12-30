package com.flashmall.config;

import com.flashmall.common.file.EvidenceStorageService;
import java.nio.file.Path;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final EvidenceStorageService storageService;

    public WebMvcConfig(EvidenceStorageService storageService) {
        this.storageService = storageService;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path evidenceDirectory = storageService.evidenceDirectory();
        String evidenceLocation = evidenceDirectory.toUri().toString();
        if (!evidenceLocation.endsWith("/")) {
            evidenceLocation += "/";
        }
        registry.addResourceHandler("/api/uploads/evidence/**")
                .addResourceLocations(evidenceLocation);
        Path imagesDirectory = storageService.imagesDirectory();
        String imagesLocation = imagesDirectory.toUri().toString();
        if (!imagesLocation.endsWith("/")) {
            imagesLocation += "/";
        }
        registry.addResourceHandler("/api/uploads/images/**")
                .addResourceLocations(imagesLocation);
    }
}
