package com.flashmall.search.controller;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.search.dto.SearchRecordRequest;
import com.flashmall.search.service.HotSearchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/search")
public class SearchController {

    private final HotSearchService hotSearchService;

    public SearchController(HotSearchService hotSearchService) {
        this.hotSearchService = hotSearchService;
    }

    @GetMapping("/hot")
    public ApiResponse<List<String>> hot(
            @RequestParam(defaultValue = "8")
            @Min(value = 1, message = "数量不能小于 1")
            @Max(value = 20, message = "数量不能超过 20") int limit) {
        return ApiResponse.ok(hotSearchService.hot(limit));
    }

    @PostMapping("/records")
    public ApiResponse<Void> record(@Valid @RequestBody SearchRecordRequest request) {
        hotSearchService.record(request.keyword());
        return ApiResponse.ok();
    }
}
