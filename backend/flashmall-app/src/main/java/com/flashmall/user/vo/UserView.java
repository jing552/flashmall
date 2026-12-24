package com.flashmall.user.vo;

import com.flashmall.user.entity.User;

public record UserView(Long id, String username, String nickname, String role) {

    public static UserView from(User user) {
        return new UserView(user.getId(), user.getUsername(), user.getNickname(), user.getRole());
    }
}
