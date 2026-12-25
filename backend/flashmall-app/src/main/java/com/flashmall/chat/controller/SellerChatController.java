package com.flashmall.chat.controller;

import com.flashmall.chat.dto.SendMessageRequest;
import com.flashmall.chat.service.ChatService;
import com.flashmall.chat.vo.ChatConversationView;
import com.flashmall.chat.vo.ChatMessageView;
import com.flashmall.chat.vo.UnreadCountView;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.shop.service.ShopService;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/seller/chat")
public class SellerChatController {

    private final ChatService chatService;
    private final ShopService shopService;

    public SellerChatController(ChatService chatService, ShopService shopService) {
        this.chatService = chatService;
        this.shopService = shopService;
    }

    @GetMapping("/conversations")
    public ApiResponse<PageResult<ChatConversationView>> conversations(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "50") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(chatService.sellerPage(shopId, page, size));
    }

    @GetMapping("/conversations/{id}/messages")
    public ApiResponse<List<ChatMessageView>> messages(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id,
            @RequestParam(required = false) @Min(value = 0, message = "afterId 不能小于 0") Long afterId,
            @RequestParam(defaultValue = "50") @Min(value = 1, message = "消息条数不能小于 1")
            @Max(value = 100, message = "消息条数不能超过 100") int limit) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(chatService.sellerMessages(shopId, id, afterId, limit));
    }

    @PostMapping("/conversations/{id}/messages")
    public ApiResponse<ChatMessageView> sendMessage(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id,
            @Valid @RequestBody SendMessageRequest request) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(chatService.sendSellerMessage(shopId, id, request));
    }

    @PostMapping("/conversations/{id}/read")
    public ApiResponse<ChatConversationView> markRead(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(chatService.markSellerRead(shopId, id));
    }

    @GetMapping("/unread-count")
    public ApiResponse<UnreadCountView> unreadCount(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(new UnreadCountView(chatService.sellerUnreadCount(shopId)));
    }
}
