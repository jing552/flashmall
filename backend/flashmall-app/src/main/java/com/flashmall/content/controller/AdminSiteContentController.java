package com.flashmall.content.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import com.flashmall.content.dto.SiteContentSaveRequest;
import com.flashmall.content.dto.SiteContentStatusRequest;
import com.flashmall.content.service.SiteContentService;
import com.flashmall.content.vo.SiteContentView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/admin/site-contents")
public class AdminSiteContentController {

    private final SiteContentService siteContentService;

    public AdminSiteContentController(SiteContentService siteContentService) {
        this.siteContentService = siteContentService;
    }

    @GetMapping
    public ApiResponse<PageResult<SiteContentView>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") long page,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量不能小于 1")
            @Max(value = 100, message = "每页数量不能超过 100") long size,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean enabled) {
        return ApiResponse.ok(siteContentService.adminPage(page, size, type, keyword, enabled));
    }

    @GetMapping("/{id}")
    public ApiResponse<SiteContentView> get(@PathVariable Long id) {
        return ApiResponse.ok(siteContentService.get(id));
    }

    @PostMapping
    public ApiResponse<SiteContentView> create(@Valid @RequestBody SiteContentSaveRequest request) {
        return ApiResponse.ok(siteContentService.create(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<SiteContentView> update(@PathVariable Long id,
                                               @Valid @RequestBody SiteContentSaveRequest request) {
        return ApiResponse.ok(siteContentService.update(id, request));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<SiteContentView> changeStatus(@PathVariable Long id,
                                                     @Valid @RequestBody SiteContentStatusRequest request) {
        return ApiResponse.ok(siteContentService.changeStatus(id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        siteContentService.delete(id);
        return ApiResponse.ok();
    }
}
