package com.flashmall.notification.vo;

import com.flashmall.notification.entity.Notification;
import java.time.LocalDateTime;

public record NotificationView(
        Long id,
        String type,
        String title,
        String content,
        String link,
        Long bizId,
        boolean read,
        LocalDateTime createdAt,
        LocalDateTime readAt) {

    public static NotificationView from(Notification notification) {
        return new NotificationView(
                notification.getId(),
                notification.getType(),
                notification.getTitle(),
                notification.getContent(),
                notification.getLink() == null ? "" : notification.getLink(),
                notification.getBizId(),
                notification.getReadAt() != null,
                notification.getCreatedAt(),
                notification.getReadAt());
    }
}
