package com.flashmall.user.vo;

import com.flashmall.user.entity.User;
import java.time.LocalDateTime;

public record UserProfileView(
        Long id,
        String username,
        String phone,
        String nickname,
        String role,
        LocalDateTime createdAt) {

    public static UserProfileView from(User user) {
        return new UserProfileView(user.getId(), user.getUsername(), user.getPhone(), user.getNickname(),
                user.getRole(), user.getCreatedAt());
    }
}
