package com.flashmall.ai.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;

public record AiActionView(
        String actionNo,
        String status,
        JsonNode card,
        LocalDateTime expiresAt,
        JsonNode result) {
}
