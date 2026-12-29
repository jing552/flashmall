package com.flashmall.ai.model;

import java.util.List;

public record AiActionCard(
        String type,
        String title,
        String summary,
        List<AiActionField> fields,
        String warning) {
}
