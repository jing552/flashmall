package com.flashmall.seckill.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.seckill.dto.SeckillSaveRequest;
import com.flashmall.seckill.dto.SeckillStatusRequest;
import com.flashmall.seckill.service.SeckillService;
import com.flashmall.seckill.vo.AdminSeckillView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
@RequestMapping("/api/admin/seckill/activities")
public class AdminSeckillController {

    private final SeckillService seckillService;

    public AdminSeckillController(SeckillService seckillService) {
        this.seckillService = seckillService;
    }

    @GetMapping
    public ApiResponse<PageResult<AdminSeckillView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(seckillService.adminPage(page, size, status, keyword));
    }

    @PostMapping
    public ApiResponse<AdminSeckillView> create(@Valid @RequestBody SeckillSaveRequest request) {
        return ApiResponse.ok(seckillService.adminCreate(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<AdminSeckillView> update(@PathVariable Long id,
                                                @Valid @RequestBody SeckillSaveRequest request) {
        return ApiResponse.ok(seckillService.adminUpdate(id, request));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<AdminSeckillView> updateStatus(@PathVariable Long id,
                                                      @Valid @RequestBody SeckillStatusRequest request) {
        return ApiResponse.ok(seckillService.adminUpdateStatus(id, request.status()));
    }
}
