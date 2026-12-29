package com.flashmall.ai.knowledge;

import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.ai.knowledge.AiKnowledgeSearchService.KnowledgeHit;
import com.flashmall.ai.tool.AiToolSupport;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AiKnowledgeTools {

    private final AiKnowledgeSearchService searchService;
    private final AiToolSupport support;

    public AiKnowledgeTools(AiKnowledgeSearchService searchService, AiToolSupport support) {
        this.searchService = searchService;
        this.support = support;
    }

    @Tool(name = "search_knowledge_base",
            description = "查询平台 FAQ、售后规则模板、商品说明等非实时知识资料。返回相关片段与来源链接；"
                    + "不用于查询订单、积分、优惠券、购物车等个人实时数据，这些请使用对应业务工具。",
            readOnly = true, concurrencySafe = true)
    public String searchKnowledgeBase(
            @ToolParam(name = "query", description = "用户问题或检索关键词") String query,
            @ToolParam(name = "docType",
                    description = "知识类型，可选：PLATFORM_FAQ / AFTER_SALES_RULE / PRODUCT_DESCRIPTION",
                    required = false) String docType,
            @ToolParam(name = "productId", description = "商品ID，可选；查询指定商品说明时传入", required = false)
            Long productId,
            @ToolParam(name = "shopId", description = "店铺ID，可选；查询店铺选择的售后规则时传入", required = false)
            Long shopId,
            AiTurnContext turnContext) {
        return support.read(turnContext, "search_knowledge_base", () -> {
            if (query == null || query.isBlank()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供要检索的问题");
            }
            List<KnowledgeHit> hits = searchService.search(query.trim(), docType, productId, shopId);
            List<Map<String, Object>> results = new ArrayList<>();
            for (KnowledgeHit hit : hits) {
                if (turnContext != null && hit.sourceUrl() != null && !hit.sourceUrl().isBlank()) {
                    turnContext.addLink("查看：" + hit.title(), hit.sourceUrl());
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("docId", hit.docId());
                item.put("docType", hit.docType());
                item.put("title", hit.title());
                item.put("snippet", hit.snippet());
                item.put("sourceUrl", hit.sourceUrl());
                item.put("score", hit.score());
                results.add(item);
            }
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("total", results.size());
            response.put("results", results);
            return response;
        });
    }
}
