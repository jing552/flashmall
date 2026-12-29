package com.flashmall.ai.model;

import java.util.Map;

public record StoredToolCall(
        String id,
        String name,
        Map<String, Object> input,
        Map<String, Object> metadata,
        String state) {
}
