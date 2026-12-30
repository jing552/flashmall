package com.flashmall.ai.knowledge;

import com.flashmall.ai.knowledge.AiKnowledgeStore.KnowledgeDocAdminRow;
import com.flashmall.ai.knowledge.AiKnowledgeStore.RetrievalLogRow;
import com.flashmall.common.api.ApiResponse;
import com.flashmall.common.api.PageResult;
import java.util.List;
import java.util.Map;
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
@RequestMapping("/api/admin/ai/knowledge")
public class AiKnowledgeAdminController {

    private final AiKnowledgeAdminService adminService;

    public AiKnowledgeAdminController(AiKnowledgeAdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/docs")
    public ApiResponse<PageResult<KnowledgeDocAdminRow>> page(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String docType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(adminService.page(page, size, docType, status, keyword));
    }

    @GetMapping("/docs/{id}")
    public ApiResponse<KnowledgeDocAdminRow> get(@PathVariable Long id) {
        return ApiResponse.ok(adminService.get(id));
    }

    @PostMapping("/docs")
    public ApiResponse<KnowledgeDocAdminRow> create(
            @RequestBody AiKnowledgeAdminService.KnowledgeDocRequest request) {
        return ApiResponse.ok(adminService.create(request));
    }

    @PutMapping("/docs/{id}")
    public ApiResponse<KnowledgeDocAdminRow> update(
            @PathVariable Long id,
            @RequestBody AiKnowledgeAdminService.KnowledgeDocRequest request) {
        return ApiResponse.ok(adminService.update(id, request));
    }

    @PatchMapping("/docs/{id}/status")
    public ApiResponse<KnowledgeDocAdminRow> changeStatus(
            @PathVariable Long id, @RequestBody StatusRequest request) {
        return ApiResponse.ok(adminService.changeStatus(id, request == null ? null : request.status()));
    }

    @DeleteMapping("/docs/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        adminService.delete(id);
        return ApiResponse.ok();
    }

    @PostMapping("/reindex")
    public ApiResponse<Map<String, Object>> reindex() {
        return ApiResponse.ok(Map.of("indexed", adminService.reindexAll()));
    }

    @PostMapping("/products/sync")
    public ApiResponse<Map<String, Object>> syncProducts() {
        return ApiResponse.ok(adminService.syncProductKnowledge());
    }

    @GetMapping("/logs")
    public ApiResponse<List<RetrievalLogRow>> logs(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(adminService.logs(limit));
    }

    @GetMapping("/eval")
    public ApiResponse<AiKnowledgeEvalService.EvalReport> eval() {
        return ApiResponse.ok(adminService.eval());
    }

    public record StatusRequest(String status) {
    }
}
