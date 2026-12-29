package com.flashmall.aftersale.controller;

import com.flashmall.aftersale.service.ReturnReasonService;
import com.flashmall.aftersale.vo.ReturnReasonView;
import com.flashmall.common.api.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/returns/reasons")
public class ReturnReasonController {

    private final ReturnReasonService service;

    public ReturnReasonController(ReturnReasonService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<ReturnReasonView>> list() {
        return ApiResponse.ok(service.listEnabled());
    }
}
