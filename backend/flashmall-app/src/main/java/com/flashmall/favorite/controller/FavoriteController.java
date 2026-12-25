package com.flashmall.favorite.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.favorite.service.FavoriteService;
import com.flashmall.favorite.vo.FavoriteToggleView;
import com.flashmall.favorite.vo.FavoriteView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;

    public FavoriteController(FavoriteService favoriteService) {
        this.favoriteService = favoriteService;
    }

    @GetMapping
    public ApiResponse<PageResult<FavoriteView>> page(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size) {
        return ApiResponse.ok(favoriteService.page(currentUser.id(), page, size));
    }

    @PostMapping("/{productId}")
    public ApiResponse<FavoriteToggleView> add(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long productId) {
        return ApiResponse.ok(favoriteService.add(currentUser.id(), productId));
    }

    @DeleteMapping("/{productId}")
    public ApiResponse<FavoriteToggleView> remove(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long productId) {
        return ApiResponse.ok(favoriteService.remove(currentUser.id(), productId));
    }

    @GetMapping("/{productId}/status")
    public ApiResponse<FavoriteToggleView> status(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long productId) {
        return ApiResponse.ok(favoriteService.status(currentUser.id(), productId));
    }
}
