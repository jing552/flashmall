package com.flashmall.ai.knowledge;

import com.flashmall.common.api.ApiResponse;
import com.flashmall.user.security.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller/ai/knowledge")
public class AiSellerKnowledgeController {

    private final AiSellerKnowledgeService sellerKnowledgeService;

    public AiSellerKnowledgeController(AiSellerKnowledgeService sellerKnowledgeService) {
        this.sellerKnowledgeService = sellerKnowledgeService;
    }

    @GetMapping("/rule")
    public ApiResponse<AiSellerKnowledgeService.ShopRuleView> rule(
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return ApiResponse.ok(sellerKnowledgeService.getRule(currentUser.id()));
    }

    @PutMapping("/rule")
    public ApiResponse<AiSellerKnowledgeService.ShopRuleView> updateRule(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestBody RuleRequest request) {
        return ApiResponse.ok(sellerKnowledgeService.updateRule(currentUser.id(),
                request == null ? null : request.ruleDocId()));
    }

    public record RuleRequest(Long ruleDocId) {
    }
}
