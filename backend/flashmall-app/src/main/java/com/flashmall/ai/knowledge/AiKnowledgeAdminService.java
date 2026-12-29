package com.flashmall.ai.knowledge;

import com.flashmall.ai.knowledge.AiKnowledgeStore.KnowledgeDocAdminRow;
import com.flashmall.ai.knowledge.AiKnowledgeStore.KnowledgeDocSave;
import com.flashmall.ai.knowledge.AiKnowledgeStore.RetrievalLogRow;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AiKnowledgeAdminService {

    private static final Set<String> DOC_TYPES = Set.of(
            "PLATFORM_FAQ", "AFTER_SALES_RULE", "PRODUCT_DESCRIPTION");
    private static final Set<String> STATUSES = Set.of("ENABLED", "DISABLED");
    private static final Set<String> OWNER_TYPES = Set.of("PLATFORM", "SELLER");

    private final AiKnowledgeStore store;
    private final AiKnowledgeIndexer indexer;
    private final AiKnowledgeEvalService evalService;
    private final JdbcTemplate jdbcTemplate;

    public AiKnowledgeAdminService(AiKnowledgeStore store, AiKnowledgeIndexer indexer,
                                   AiKnowledgeEvalService evalService, JdbcTemplate jdbcTemplate) {
        this.store = store;
        this.indexer = indexer;
        this.evalService = evalService;
        this.jdbcTemplate = jdbcTemplate;
    }

    public PageResult<KnowledgeDocAdminRow> page(long page, long size, String docType, String status,
                                                  String keyword) {
        long safePage = Math.max(1, page);
        long safeSize = Math.max(1, Math.min(100, size));
        String type = normalizeOptional(docType, DOC_TYPES, "知识类型");
        String docStatus = normalizeOptional(status, STATUSES, "状态");
        long total = store.countDocs(type, docStatus, keyword);
        List<KnowledgeDocAdminRow> records = store.listDocs(type, docStatus, keyword,
                (int) safeSize, (int) ((safePage - 1) * safeSize));
        return new PageResult<>(records, total, safePage, safeSize);
    }

    public KnowledgeDocAdminRow get(long id) {
        return store.findDocById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "知识文档不存在"));
    }

    public KnowledgeDocAdminRow create(KnowledgeDocRequest request) {
        KnowledgeDocSave save = validate(request);
        long id = store.insertDoc(save);
        indexer.indexPendingDocuments();
        return get(id);
    }

    public KnowledgeDocAdminRow update(long id, KnowledgeDocRequest request) {
        get(id);
        KnowledgeDocSave save = validate(request);
        store.updateDoc(id, save);
        indexer.indexPendingDocuments();
        return get(id);
    }

    public KnowledgeDocAdminRow changeStatus(long id, String status) {
        get(id);
        String normalized = normalizeStatus(status);
        store.updateDocStatus(id, normalized);
        if ("ENABLED".equals(normalized)) {
            indexer.indexPendingDocuments();
        }
        return get(id);
    }

    public void delete(long id) {
        get(id);
        store.deleteDoc(id);
    }

    public int reindexAll() {
        return indexer.reindexAll();
    }

    public List<RetrievalLogRow> logs(int limit) {
        return store.listRetrievalLogs(limit);
    }

    public AiKnowledgeEvalService.EvalReport eval() {
        return evalService.runEval();
    }

    private KnowledgeDocSave validate(KnowledgeDocRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写知识文档内容");
        }
        String docType = normalizeRequired(request.docType(), DOC_TYPES, "知识类型");
        String title = request.title() == null ? "" : request.title().trim();
        if (title.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写文档标题");
        }
        if (title.length() > 200) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文档标题不能超过 200 个字符");
        }
        String content = request.content() == null ? "" : request.content().trim();
        if (content.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写文档内容");
        }
        if (content.length() > 50_000) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文档内容不能超过 50000 个字符");
        }
        String status = request.status() == null || request.status().isBlank()
                ? "ENABLED" : normalizeStatus(request.status());
        boolean template = Boolean.TRUE.equals(request.isTemplate());
        if (template && !"AFTER_SALES_RULE".equals(docType)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "只有售后规则文档可设为模板");
        }
        Long productId = request.productId();
        if ("PRODUCT_DESCRIPTION".equals(docType)) {
            if (productId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "商品说明必须关联商品 ID");
            }
            Long productCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM products WHERE id = ?", Long.class, productId);
            if (productCount == null || productCount == 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "关联商品不存在");
            }
        }
        Long shopId = request.shopId();
        if (shopId != null) {
            Long shopCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM shops WHERE id = ?", Long.class, shopId);
            if (shopCount == null || shopCount == 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "关联店铺不存在");
            }
        }
        String ownerType = request.ownerType() == null || request.ownerType().isBlank()
                ? (shopId != null ? "SELLER" : "PLATFORM")
                : normalizeRequired(request.ownerType(), OWNER_TYPES, "归属类型");
        String sourceUrl = request.sourceUrl() == null ? "" : request.sourceUrl().trim();
        if (sourceUrl.isEmpty()) {
            sourceUrl = defaultSourceUrl(docType, productId);
        }
        if (sourceUrl.length() > 500) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "来源链接不能超过 500 个字符");
        }
        return new KnowledgeDocSave(docType, ownerType, shopId, productId, title, content,
                sourceUrl, template, status);
    }

    private static String defaultSourceUrl(String docType, Long productId) {
        return switch (docType) {
            case "PRODUCT_DESCRIPTION" -> productId == null ? "" : "/products/" + productId;
            case "AFTER_SALES_RULE" -> "/orders?section=returns";
            default -> "/";
        };
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "状态不能为空");
        }
        return normalizeRequired(status, STATUSES, "状态");
    }

    private static String normalizeOptional(String value, Set<String> allowed, String label) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return normalizeRequired(value, allowed, label);
    }

    private static String normalizeRequired(String value, Set<String> allowed, String label) {
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的" + label + ": " + value);
        }
        return normalized;
    }

    public record KnowledgeDocRequest(String docType, String ownerType, Long shopId, Long productId,
                                      String title, String content, String sourceUrl,
                                      Boolean isTemplate, String status) {
    }
}
