package com.flashmall.ai.profile;

import com.flashmall.ai.service.AiChatService;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.user.security.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai/profile")
public class AiUserProfileController {

    private final AiUserProfileService profileService;
    private final AiChatService chatService;

    public AiUserProfileController(AiUserProfileService profileService, AiChatService chatService) {
        this.profileService = profileService;
        this.chatService = chatService;
    }

    @GetMapping
    public ApiResponse<AiUserProfileView> get(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        return ApiResponse.ok(profileService.get(userId));
    }

    @PutMapping
    public ApiResponse<AiUserProfileView> update(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                 @RequestBody(required = false) AiUserProfileRequest request) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        AiUserProfileRequest safeRequest = request == null
                ? new AiUserProfileRequest(null, null, null, null, null, null, null, null)
                : request;
        return ApiResponse.ok(profileService.update(userId, safeRequest));
    }

    @DeleteMapping
    public ApiResponse<Void> clear(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        Long userId = requireUser(currentUser);
        chatService.requireEnabled();
        profileService.clear(userId);
        return ApiResponse.ok();
    }

    private static Long requireUser(AuthenticatedUser currentUser) {
        if (currentUser == null || currentUser.id() == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录后再使用 AI 客服");
        }
        return currentUser.id();
    }
}
