package com.flashmall.review.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.review.dto.ReplyReviewRequest;
import com.flashmall.review.service.ReviewService;
import com.flashmall.review.vo.ReviewView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/reviews")
public class AdminReviewController {

    private final ReviewService reviewService;

    public AdminReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    public ApiResponse<PageResult<ReviewView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) @Min(value = 1, message = "评分需在 1-5 之间")
            @Max(value = 5, message = "评分需在 1-5 之间") Integer rating,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean replied) {
        return ApiResponse.ok(reviewService.adminPage(page, size, productId, rating, keyword, replied));
    }

    @PutMapping("/{id}/reply")
    public ApiResponse<ReviewView> reply(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                         @PathVariable Long id,
                                         @Valid @RequestBody ReplyReviewRequest request) {
        return ApiResponse.ok(reviewService.reply(id, currentUser.id(), request));
    }

    @DeleteMapping("/{id}/reply")
    public ApiResponse<ReviewView> deleteReply(@PathVariable Long id) {
        return ApiResponse.ok(reviewService.deleteReply(id));
    }
}
