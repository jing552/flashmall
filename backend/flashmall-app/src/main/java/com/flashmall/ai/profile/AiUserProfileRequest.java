package com.flashmall.ai.profile;

import java.math.BigDecimal;
import java.util.List;

public record AiUserProfileRequest(
        List<String> preferredCategories,
        BigDecimal budgetMin,
        BigDecimal budgetMax,
        List<String> preferredBrands,
        String preferredSpecs,
        String communicationStyle,
        String afterSalesPreference,
        Long preferredAddressId) {
}
