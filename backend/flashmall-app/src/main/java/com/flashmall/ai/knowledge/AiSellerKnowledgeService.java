package com.flashmall.ai.knowledge;

import com.flashmall.ai.knowledge.AiKnowledgeStore.KnowledgeDocAdminRow;
import com.flashmall.ai.knowledge.AiKnowledgeStore.RuleTemplateRow;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.service.ShopService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AiSellerKnowledgeService {

    private final AiKnowledgeStore store;
    private final ShopService shopService;

    public AiSellerKnowledgeService(AiKnowledgeStore store, ShopService shopService) {
        this.store = store;
        this.shopService = shopService;
    }

    public ShopRuleView getRule(Long sellerUserId) {
        Shop shop = shopService.requireShopBySellerId(sellerUserId);
        Long selectedRuleDocId = store.findShopRuleDocId(shop.getId()).orElse(null);
        return new ShopRuleView(shop.getId(), shop.getName(), selectedRuleDocId, store.findRuleTemplates());
    }

    public ShopRuleView updateRule(Long sellerUserId, Long ruleDocId) {
        Shop shop = shopService.requireShopBySellerId(sellerUserId);
        if (ruleDocId == null) {
            store.deleteShopRuleSelection(shop.getId());
            return getRule(sellerUserId);
        }
        KnowledgeDocAdminRow doc = store.findDocById(ruleDocId)
                .orElseThrow(() -> new BusinessException(ErrorCode.BAD_REQUEST, "请选择可用的售后规则模板"));
        if (!"AFTER_SALES_RULE".equals(doc.docType()) || !doc.template()
                || !"ENABLED".equals(doc.status())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择可用的售后规则模板");
        }
        store.upsertShopRuleSelection(shop.getId(), ruleDocId);
        return getRule(sellerUserId);
    }

    public record ShopRuleView(long shopId, String shopName, Long selectedRuleDocId,
                               List<RuleTemplateRow> templates) {
    }
}
