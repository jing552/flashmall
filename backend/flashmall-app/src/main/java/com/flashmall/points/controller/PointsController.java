package com.flashmall.points.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.points.service.PointsService;
import com.flashmall.points.vo.PointsActionView;
import com.flashmall.points.vo.PointsGameSpinView;
import com.flashmall.points.vo.PointsLedgerView;
import com.flashmall.points.vo.PointsOverviewView;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/points")
public class PointsController {

    private final PointsService pointsService;

    public PointsController(PointsService pointsService) {
        this.pointsService = pointsService;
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
}
