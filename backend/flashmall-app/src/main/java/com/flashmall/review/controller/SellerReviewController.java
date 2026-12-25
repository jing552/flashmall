package com.flashmall.review.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.review.dto.ReplyReviewRequest;
import com.flashmall.review.service.ReviewService;
import com.flashmall.review.vo.ReviewView;
import com.flashmall.shop.service.ShopService;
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
@RequestMapping("/api/seller/reviews")
public class SellerReviewController {

    private final ReviewService reviewService;
    private final ShopService shopService;

    public SellerReviewController(ReviewService reviewService, ShopService shopService) {
        this.reviewService = reviewService;
        this.shopService = shopService;
    }

    @GetMapping
    public ApiResponse<PageResult<ReviewView>> page(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) @Min(value = 1, message = "评分需在 1-5 之间")
            @Max(value = 5, message = "评分需在 1-5 之间") Integer rating,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean replied) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(reviewService.sellerPage(shopId, page, size, productId, rating, keyword, replied));
    }

    @PutMapping("/{id}/reply")
    public ApiResponse<ReviewView> reply(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                         @PathVariable Long id,
                                         @Valid @RequestBody ReplyReviewRequest request) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(reviewService.replyForShop(shopId, id, currentUser.id(), request));
    }

    @DeleteMapping("/{id}/reply")
    public ApiResponse<ReviewView> deleteReply(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                               @PathVariable Long id) {
        Long shopId = shopService.requireShopBySellerId(currentUser.id()).getId();
        return ApiResponse.ok(reviewService.deleteReplyForShop(shopId, id));
    }
}
