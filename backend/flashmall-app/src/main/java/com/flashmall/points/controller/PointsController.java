package com.flashmall.points.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.points.dto.PointsRedeemRequest;
import com.flashmall.points.service.PointsMallService;
import com.flashmall.points.service.PointsService;
import com.flashmall.points.vo.PointsActionView;
import com.flashmall.points.vo.PointsGameSpinView;
import com.flashmall.points.vo.PointsLedgerView;
import com.flashmall.points.vo.PointsOverviewView;
import com.flashmall.points.vo.PointsRedeemResult;
import com.flashmall.points.vo.PointsRedemptionView;
import com.flashmall.points.vo.PointsRewardView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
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
@RequestMapping("/api/points")
public class PointsController {

    private final PointsService pointsService;
    private final PointsMallService pointsMallService;

    public PointsController(PointsService pointsService, PointsMallService pointsMallService) {
        this.pointsService = pointsService;
        this.pointsMallService = pointsMallService;
    }

    @GetMapping("/overview")
    public ApiResponse<PointsOverviewView> overview(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(pointsService.overview(currentUser.id()));
    }

    @GetMapping("/ledger")
    public ApiResponse<PageResult<PointsLedgerView>> ledger(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size) {
        return ApiResponse.ok(pointsService.ledger(currentUser.id(), page, size));
    }

    @PostMapping("/checkin")
    public ApiResponse<PointsActionView> checkIn(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(pointsService.checkIn(currentUser.id()));
    }

    @PostMapping("/game/spin")
    public ApiResponse<PointsGameSpinView> spin(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(pointsService.spin(currentUser.id()));
    }

    @GetMapping("/rewards")
    public ApiResponse<List<PointsRewardView>> rewards(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(pointsMallService.rewards(currentUser.id()));
    }

    @PostMapping("/redemptions")
    public ApiResponse<PointsRedeemResult> redeem(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody PointsRedeemRequest request) {
        return ApiResponse.ok(pointsMallService.redeem(currentUser.id(), request));
    }

    @GetMapping("/redemptions")
    public ApiResponse<PageResult<PointsRedemptionView>> redemptions(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size) {
        return ApiResponse.ok(pointsMallService.myRedemptions(currentUser.id(), page, size));
    }

    @PostMapping("/redemptions/{id}/confirm")
    public ApiResponse<PointsRedemptionView> confirmReceipt(
            @AuthenticationPrincipal AuthenticatedUser currentUser, @PathVariable Long id) {
        return ApiResponse.ok(pointsMallService.confirmReceipt(currentUser.id(), id));
    }
}
