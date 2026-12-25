package com.flashmall.shop.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.shop.dto.SellerApplicationRequest;
import com.flashmall.shop.service.SellerApplicationService;
import com.flashmall.shop.vo.SellerApplicationView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller-applications")
public class SellerApplicationController {

    private final SellerApplicationService applicationService;

    public SellerApplicationController(SellerApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @GetMapping("/me")
    public ApiResponse<SellerApplicationView> mine(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(applicationService.latestForUser(currentUser.id()));
    }

    @PostMapping
    public ApiResponse<SellerApplicationView> submit(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody SellerApplicationRequest request) {
        return ApiResponse.ok(applicationService.submit(currentUser.id(), request));
    }
}
