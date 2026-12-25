package com.flashmall.admin.controller;

import com.flashmall.admin.service.AdminDashboardService;
import com.flashmall.admin.vo.DashboardOverviewView;
import com.flashmall.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/dashboard")
public class AdminDashboardController {

    private final AdminDashboardService dashboardService;

    public AdminDashboardController(AdminDashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/overview")
    public ApiResponse<DashboardOverviewView> overview() {
        return ApiResponse.ok(dashboardService.overview());
    }
}
