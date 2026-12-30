package com.flashmall.ai.observability;

import com.flashmall.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/ai")
public class AiAdminStatsController {

    private final AiAdminStatsService statsService;

    public AiAdminStatsController(AiAdminStatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/stats")
    public ApiResponse<AiAdminStatsService.AiStatsView> stats(
            @RequestParam(defaultValue = "7") int days) {
        return ApiResponse.ok(statsService.stats(days));
    }

    @GetMapping("/feedback")
    public ApiResponse<java.util.List<AiAdminStatsService.AdminFeedbackRow>> feedback(
            @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(statsService.feedback(limit));
    }
}
