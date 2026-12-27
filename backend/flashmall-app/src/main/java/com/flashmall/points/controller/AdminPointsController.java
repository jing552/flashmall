package com.flashmall.points.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.points.dto.PointsAdminAdjustRequest;
import com.flashmall.points.dto.PointsRewardSaveRequest;
import com.flashmall.points.dto.PointsRewardStatusRequest;
import com.flashmall.points.dto.PointsRulesSaveRequest;
import com.flashmall.points.service.PointsAdminService;
import com.flashmall.points.service.PointsRuleService;
import com.flashmall.points.vo.AdminPointsRedemptionView;
import com.flashmall.points.vo.AdminPointsRewardView;
import com.flashmall.points.vo.PointsAdjustView;
import com.flashmall.points.vo.PointsRulesView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/points")
public class AdminPointsController {

    private final PointsAdminService pointsAdminService;
    private final PointsRuleService pointsRuleService;

    public AdminPointsController(PointsAdminService pointsAdminService, PointsRuleService pointsRuleService) {
        this.pointsAdminService = pointsAdminService;
        this.pointsRuleService = pointsRuleService;
    }

    @GetMapping("/rules")
    public ApiResponse<PointsRulesView> rules() {
        return ApiResponse.ok(pointsRuleService.current());
    }

    @PutMapping("/rules")
    public ApiResponse<PointsRulesView> updateRules(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                    @Valid @RequestBody PointsRulesSaveRequest request) {
        return ApiResponse.ok(pointsRuleService.update(request, currentUser.id()));
    }

    @GetMapping("/rewards")
    public ApiResponse<PageResult<AdminPointsRewardView>> rewardPage(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String rewardType,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(pointsAdminService.rewardPage(page, size, status, rewardType, keyword));
    }

    @PostMapping("/rewards")
    public ApiResponse<AdminPointsRewardView> createReward(@Valid @RequestBody PointsRewardSaveRequest request) {
        return ApiResponse.ok(pointsAdminService.createReward(request));
    }

    @PutMapping("/rewards/{id}")
    public ApiResponse<AdminPointsRewardView> updateReward(@PathVariable Long id,
                                                           @Valid @RequestBody PointsRewardSaveRequest request) {
        return ApiResponse.ok(pointsAdminService.updateReward(id, request));
    }

    @PatchMapping("/rewards/{id}/status")
    public ApiResponse<AdminPointsRewardView> updateRewardStatus(@PathVariable Long id,
                                                                 @RequestBody PointsRewardStatusRequest request) {
        return ApiResponse.ok(pointsAdminService.updateRewardStatus(id, request.status()));
    }

    @GetMapping("/redemptions")
    public ApiResponse<PageResult<AdminPointsRedemptionView>> redemptionPage(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(pointsAdminService.redemptionPage(page, size, status, keyword));
    }

    @PostMapping("/redemptions/{id}/ship")
    public ApiResponse<AdminPointsRedemptionView> shipRedemption(@PathVariable Long id) {
        return ApiResponse.ok(pointsAdminService.shipRedemption(id));
    }

    @PostMapping("/adjust")
    public ApiResponse<PointsAdjustView> adjustPoints(@Valid @RequestBody PointsAdminAdjustRequest request) {
        return ApiResponse.ok(pointsAdminService.adjustPoints(request));
    }
}
