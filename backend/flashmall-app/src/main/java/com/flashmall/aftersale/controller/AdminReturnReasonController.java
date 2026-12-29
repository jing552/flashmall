package com.flashmall.aftersale.controller;

import com.flashmall.aftersale.dto.ReturnReasonRequest;
import com.flashmall.aftersale.service.ReturnReasonService;
import com.flashmall.aftersale.vo.ReturnReasonView;
import com.flashmall.common.api.ApiResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/return-reasons")
public class AdminReturnReasonController {

    private final ReturnReasonService service;

    public AdminReturnReasonController(ReturnReasonService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<ReturnReasonView>> list() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping
    public ApiResponse<ReturnReasonView> create(@Valid @RequestBody ReturnReasonRequest request) {
        return ApiResponse.ok(service.create(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<ReturnReasonView> update(@PathVariable Long id,
                                                @Valid @RequestBody ReturnReasonRequest request) {
        return ApiResponse.ok(service.update(id, request));
    }
}
