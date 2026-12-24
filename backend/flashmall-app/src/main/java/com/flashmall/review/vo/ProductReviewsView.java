package com.flashmall.review.vo;

import com.flashmall.common.api.PageResult;
import java.math.BigDecimal;

public record ProductReviewsView(
        BigDecimal averageRating,
        long reviewCount,
        PageResult<PublicReviewView> reviews) {
}
