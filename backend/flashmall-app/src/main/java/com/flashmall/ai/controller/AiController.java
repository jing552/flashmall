package com.flashmall.ai.controller;

import com.flashmall.ai.model.AiActionView;
import com.flashmall.ai.model.AiConversationView;
import com.flashmall.ai.model.AiFeedbackView;
import com.flashmall.ai.model.AiMessageView;
import com.flashmall.ai.service.AiChatService;
import com.flashmall.ai.service.AiConversationService;
import com.flashmall.ai.service.AiFeedbackService;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.user.security.AuthenticatedUser;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final AiChatService chatService;
    private final AiConversationService conversationService;
    private final AiFeedbackService feedbackService;

    public AiController(AiChatService chatService, AiConversationService conversationService,
                        AiFeedbackService feedbackService) {
        this.chatService = chatService;
        this.conversationService = conversationService;
        this.feedbackService = feedbackService;
    }

    @GetMapping("/config")
    public ApiResponse<Map<String, Object>> config(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(chatService.config());
    }

    @PostMapping("/chat")
    public SseEmitter chat(@AuthenticationPrincipal AuthenticatedUser currentUser,
                           @RequestBody ChatRequest request) {
        Long userId = requireUser(currentUser);
        return chatService.chat(userId, request == null ? null : request.conversationNo(),
                request == null ? null : request.message(),
                request == null ? null : request.productId(),
                request == null ? null : request.orderId());
    }

    @PostMapping("/messages/{messageId}/feedback")
    public ApiResponse<AiFeedbackView> feedback(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                @PathVariable Long messageId,
                                                @RequestBody FeedbackRequest request) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        return ApiResponse.ok(feedbackService.saveFeedback(userId, messageId,
                request == null ? null : request.rating(),
                request == null ? null : request.reason(),
                request == null ? null : request.comment()));
    }

    @PostMapping("/actions/{actionNo}/confirm")
    public SseEmitter confirm(@AuthenticationPrincipal AuthenticatedUser currentUser,
                              @PathVariable String actionNo,
                              @RequestBody(required = false) ConfirmRequest request) {
        Long userId = requireUser(currentUser);
        return chatService.confirmAction(userId, actionNo, request != null && Boolean.TRUE.equals(request.approved()));
    }

    @GetMapping("/actions/{actionNo}")
    public ApiResponse<AiActionView> action(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                            @PathVariable String actionNo) {
        Long userId = requireUser(currentUser);
        return ApiResponse.ok(chatService.getActionView(userId, actionNo));
    }

    @GetMapping("/conversations")
    public ApiResponse<PageResult<AiConversationView>> conversations(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        return ApiResponse.ok(conversationService.listConversations(userId, safePage(page), safeSize(size)));
    }

    @GetMapping("/conversations/{conversationNo}/messages")
    public ApiResponse<PageResult<AiMessageView>> messages(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable String conversationNo,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "100") long size) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        return ApiResponse.ok(conversationService.listMessages(conversationNo, userId,
                safePage(page), Math.min(200, safeSize(size))));
    }

    @PutMapping("/conversations/{conversationNo}")
    public ApiResponse<AiConversationView> rename(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable String conversationNo,
            @RequestBody RenameRequest request) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        return ApiResponse.ok(conversationService.rename(conversationNo, userId,
                request == null ? "" : request.title()));
    }

    @DeleteMapping("/conversations/{conversationNo}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                    @PathVariable String conversationNo) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        conversationService.deleteConversation(conversationNo, userId);
        return ApiResponse.ok();
    }

    private static Long requireUser(AuthenticatedUser currentUser) {
        if (currentUser == null || currentUser.id() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录后再使用 AI 客服");
        }
        return currentUser.id();
    }

    private static long safePage(long page) {
        return Math.max(1, page);
    }

    private static long safeSize(long size) {
        return Math.max(1, Math.min(100, size));
    }

    public record ChatRequest(String conversationNo, String message, Long productId, Long orderId) {
    }

    public record FeedbackRequest(String rating, String reason, String comment) {
    }

    public record ConfirmRequest(Boolean approved) {
    }

    public record RenameRequest(String title) {
    }
}
