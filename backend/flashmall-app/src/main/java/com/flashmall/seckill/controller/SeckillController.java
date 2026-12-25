package com.flashmall.seckill.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.seckill.service.SeckillService;
import com.flashmall.seckill.vo.SeckillActivityView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seckill/activities")
public class SeckillController {

    private final SeckillService seckillService;

    public SeckillController(SeckillService seckillService) {
        this.seckillService = seckillService;
    }

    @GetMapping
    public ApiResponse<List<SeckillActivityView>> list() {
        return ApiResponse.ok(seckillService.listPublic());
    }

    @GetMapping("/{id}")
    public ApiResponse<SeckillActivityView> detail(@PathVariable Long id) {
        return ApiResponse.ok(seckillService.getPublic(id));
    }
}
