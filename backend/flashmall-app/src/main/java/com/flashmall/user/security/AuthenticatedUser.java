package com.flashmall.user.security;

import java.time.Instant;

public record AuthenticatedUser(Long id, String username, String role, String tokenId, Instant expiresAt) {
}
