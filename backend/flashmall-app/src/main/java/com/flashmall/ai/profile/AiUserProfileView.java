package com.flashmall.ai.profile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record AiUserProfileView(
        boolean configured,
        List<String> preferredCategories,
        BigDecimal budgetMin,
        BigDecimal budgetMax,
        List<String> preferredBrands,
        String preferredSpecs,
        String communicationStyle,
        String afterSalesPreference,
        Long preferredAddressId,
        PreferredAddressView preferredAddress,
        LocalDateTime updatedAt) {

    public record PreferredAddressView(
            Long id,
            String tag,
            String receiverName,
            String phoneMasked,
            String addressMasked) {
    }
}
