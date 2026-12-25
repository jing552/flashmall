package com.flashmall.notification.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.notification.vo.NotificationBatchReadView;
import com.flashmall.notification.vo.NotificationUnreadCountView;
import com.flashmall.notification.vo.NotificationView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ApiResponse<PageResult<NotificationView>> page(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) Boolean unreadOnly) {
        return ApiResponse.ok(notificationService.page(currentUser.id(), page, size, unreadOnly));
    }

    @GetMapping("/unread-count")
    public ApiResponse<NotificationUnreadCountView> unreadCount(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(new NotificationUnreadCountView(notificationService.unreadCount(currentUser.id())));
    }

    @PostMapping("/{id}/read")
    public ApiResponse<NotificationView> markRead(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                  @PathVariable Long id) {
        return ApiResponse.ok(notificationService.markRead(currentUser.id(), id));
    }

    @PostMapping("/read-all")
    public ApiResponse<NotificationBatchReadView> markAllRead(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(new NotificationBatchReadView(notificationService.markAllRead(currentUser.id())));
    }
}
