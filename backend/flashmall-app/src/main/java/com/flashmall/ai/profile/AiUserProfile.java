package com.flashmall.ai.profile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record AiUserProfile(
        Long userId,
        List<String> preferredCategories,
        BigDecimal budgetMin,
        BigDecimal budgetMax,
        List<String> preferredBrands,
        String preferredSpecs,
        String communicationStyle,
        String afterSalesPreference,
        Long preferredAddressId,
        LocalDateTime updatedAt) {
}
