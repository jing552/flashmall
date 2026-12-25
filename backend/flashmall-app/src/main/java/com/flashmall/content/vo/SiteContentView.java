package com.flashmall.content.vo;

import com.flashmall.content.entity.SiteContent;
import java.time.LocalDateTime;

public record SiteContentView(
        Long id,
        String type,
        String title,
        String subtitle,
        String content,
        String imageUrl,
        String linkUrl,
        String linkText,
        int sortOrder,
        boolean enabled,
        LocalDateTime startAt,
        LocalDateTime endAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static SiteContentView from(SiteContent content) {
        return new SiteContentView(
                content.getId(),
                content.getType(),
                content.getTitle(),
                content.getSubtitle() == null ? "" : content.getSubtitle(),
                content.getContent() == null ? "" : content.getContent(),
                content.getImageUrl() == null ? "" : content.getImageUrl(),
                content.getLinkUrl() == null ? "" : content.getLinkUrl(),
                content.getLinkText() == null ? "" : content.getLinkText(),
                content.getSortOrder() == null ? 0 : content.getSortOrder(),
                Boolean.TRUE.equals(content.getEnabled()),
                content.getStartAt(),
                content.getEndAt(),
                content.getCreatedAt(),
                content.getUpdatedAt());
    }
}
