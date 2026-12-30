package com.flashmall.aftersale.controller;

import com.flashmall.aftersale.service.ReturnRejectTemplateService;
import com.flashmall.aftersale.service.ReturnRejectTemplateService.RejectTemplateView;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.user.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller/return-reject-templates")
public class SellerReturnRejectTemplateController {

    private final ReturnRejectTemplateService service;

    public SellerReturnRejectTemplateController(ReturnRejectTemplateService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<RejectTemplateView>> list(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(service.list(currentUser.id()));
    }

    @PostMapping
    public ApiResponse<RejectTemplateView> create(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody TemplateRequest request) {
        return ApiResponse.ok(service.create(currentUser.id(), request.content()));
    }

    @PutMapping("/{id}")
    public ApiResponse<RejectTemplateView> update(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable Long id,
            @Valid @RequestBody TemplateRequest request) {
        return ApiResponse.ok(service.update(currentUser.id(), id, request.content()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                    @PathVariable Long id) {
        service.delete(currentUser.id(), id);
        return ApiResponse.ok();
    }

    public record TemplateRequest(
            @NotBlank(message = "请填写拒绝原因内容")
            @Size(max = 200, message = "拒绝原因不能超过 200 个字符")
            String content) {
    }
}
