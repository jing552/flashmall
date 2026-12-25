package com.flashmall.chat.websocket;

import com.flashmall.user.security.TokenService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final TokenService tokenService;

    public StompAuthChannelInterceptor(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || !StompCommand.CONNECT.equals(accessor.getCommand())) {
            return message;
        }
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null) {
            header = accessor.getFirstNativeHeader("authorization");
        }
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            throw new MessagingException("未登录或登录已过期");
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        TokenService.AccessTokenClaims claims = tokenService.parseAccessToken(token)
                .filter(parsed -> !tokenService.isBlacklisted(parsed.tokenId()))
                .orElseThrow(() -> new MessagingException("未登录或登录已过期"));
        accessor.setUser(new StompPrincipal(claims.userId(), claims.username(), claims.role()));
        return message;
    }
}
