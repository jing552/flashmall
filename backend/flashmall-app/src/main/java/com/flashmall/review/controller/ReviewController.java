package com.flashmall.review.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.review.dto.CreateReviewRequest;
import com.flashmall.review.service.ReviewService;
import com.flashmall.review.vo.ProductReviewsView;
import com.flashmall.review.vo.ReviewView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/products/{productId}/reviews")
    public ApiResponse<ProductReviewsView> publicReviews(
            @PathVariable Long productId,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size) {
        return ApiResponse.ok(reviewService.publicReviews(productId, page, size));
    }

    @PostMapping("/orders/{orderId}/items/{itemId}/review")
    public ApiResponse<ReviewView> create(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                          @PathVariable Long orderId,
                                          @PathVariable Long itemId,
                                          @Valid @RequestBody CreateReviewRequest request) {
        return ApiResponse.ok(reviewService.create(currentUser.id(), orderId, itemId, request));
    }
}
