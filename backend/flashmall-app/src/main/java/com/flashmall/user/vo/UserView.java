package com.flashmall.user.vo;

import com.flashmall.user.entity.User;

public record UserView(Long id, String username, String phone, String nickname, String role, Long shopId) {

    public static UserView from(User user, Long shopId) {
        return new UserView(user.getId(), user.getUsername(), user.getPhone(), user.getNickname(),
                user.getRole(), shopId);
    }
}
