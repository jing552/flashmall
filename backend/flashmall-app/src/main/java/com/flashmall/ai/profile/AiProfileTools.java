package com.flashmall.ai.profile;

import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.ai.profile.AiUserProfileView.PreferredAddressView;
import com.flashmall.ai.tool.AiToolSupport;
import com.flashmall.product.service.ProductService;
import com.flashmall.product.vo.ProductView;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AiProfileTools {

    private final AiUserProfileService profileService;
    private final ProductService productService;
    private final AiToolSupport support;

    public AiProfileTools(AiUserProfileService profileService, ProductService productService,
                          AiToolSupport support) {
        this.profileService = profileService;
        this.productService = productService;
        this.support = support;
    }

    @Tool(name = "get_user_profile",
            description = "查询当前登录用户主动设置的 AI 偏好画像（偏好分类、预算区间、偏好品牌/规格、沟通风格、"
                    + "售后偏好、常用收货地址脱敏信息）。当用户要求商品推荐、预算/品牌筛选、个性化建议或询问自己偏好时调用；"
                    + "未设置时返回默认空画像，不要编造。",
            readOnly = true, concurrencySafe = true)
    public String getUserProfile(AiTurnContext turnContext) {
        return support.readCached(turnContext, "get_user_profile", () -> {
            AiUserProfileView view = profileService.get(turnContext.userId());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("configured", view.configured());
            result.put("preferredCategories", view.preferredCategories());
            result.put("budgetMin", view.budgetMin());
            result.put("budgetMax", view.budgetMax());
            result.put("preferredBrands", view.preferredBrands());
            result.put("preferredSpecs", view.preferredSpecs());
            result.put("communicationStyle", view.communicationStyle());
            result.put("afterSalesPreference", view.afterSalesPreference());
            PreferredAddressView address = view.preferredAddress();
            if (address == null) {
                result.put("preferredAddress", null);
            } else {
                Map<String, Object> addressMap = new LinkedHashMap<>();
                addressMap.put("id", address.id());
                addressMap.put("tag", address.tag());
                addressMap.put("receiverName", address.receiverName());
                addressMap.put("phoneMasked", address.phoneMasked());
                addressMap.put("addressMasked", address.addressMasked());
                result.put("preferredAddress", addressMap);
            }
            return result;
        });
    }

    @Tool(name = "recommend_products",
            description = "根据当前用户的偏好画像（偏好分类、预算区间、偏好品牌）自动推荐在售商品；"
                    + "画像为空时按销量推荐。可在用户说“按我的偏好推荐商品”或没有明确筛选条件时一次完成推荐。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String recommendProducts(
            @ToolParam(name = "keyword", description = "可选关键词，用于在偏好范围内进一步筛选", required = false) String keyword,
            @ToolParam(name = "limit", description = "返回商品数量 1-10，默认 5", required = false) Integer limit,
            AiTurnContext turnContext) {
        return support.read(turnContext, "recommend_products", () -> {
            AiUserProfileView profile = profileService.get(turnContext.userId());
            int size = limit == null ? 5 : Math.max(1, Math.min(10, limit));
            int fetchSize = Math.min(30, Math.max(size * 3, 10));
            String query = keyword == null || keyword.isBlank() ? null : keyword.trim();
            var page = productService.publicPage(1, fetchSize, null, null, query, "sales_desc",
                    profile.budgetMin(), profile.budgetMax(), true);
            List<ScoredProduct> scored = new ArrayList<>();
            for (int i = 0; i < page.records().size(); i++) {
                ProductView product = page.records().get(i);
                int score = product.stock() > 0 ? 1 : 0;
                String reason = "销量推荐";
                boolean brandMatch = matchesBrand(product.name(), profile.preferredBrands());
                boolean categoryMatch = matchesCategory(product.categoryName(), profile.preferredCategories());
                if (brandMatch) {
                    score += 4;
                    reason = "匹配偏好品牌";
                }
                if (categoryMatch) {
                    score += 2;
                    reason = brandMatch ? "匹配偏好品牌与分类" : "匹配偏好分类";
                }
                scored.add(new ScoredProduct(product, score, reason, i));
            }
            scored.sort(Comparator.comparingInt(ScoredProduct::score).reversed()
                    .thenComparingInt(ScoredProduct::originalIndex));
            List<Map<String, Object>> products = new ArrayList<>();
            for (ScoredProduct item : scored) {
                if (products.size() >= size) {
                    break;
                }
                ProductView product = item.product();
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("productId", product.id());
                map.put("name", product.name());
                map.put("price", product.price());
                map.put("categoryName", product.categoryName());
                map.put("shopId", product.shopId());
                map.put("shopName", product.shopName());
                map.put("hasStock", product.stock() > 0);
                map.put("recommendReason", item.reason());
                products.add(map);
                if (turnContext != null) {
                    turnContext.addLink("查看商品：" + product.name(), "/products/" + product.id());
                }
            }
            Map<String, Object> applied = new LinkedHashMap<>();
            applied.put("preferredCategories", profile.preferredCategories());
            applied.put("preferredBrands", profile.preferredBrands());
            applied.put("budgetMin", profile.budgetMin());
            applied.put("budgetMax", profile.budgetMax());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("configured", profile.configured());
            result.put("appliedPreferences", applied);
            result.put("total", products.size());
            result.put("products", products);
            return result;
        });
    }

    private static boolean matchesBrand(String productName, List<String> brands) {
        if (productName == null || brands == null || brands.isEmpty()) {
            return false;
        }
        String lowerName = productName.toLowerCase(Locale.ROOT);
        return brands.stream().filter(brand -> brand != null && !brand.isBlank())
                .anyMatch(brand -> lowerName.contains(brand.toLowerCase(Locale.ROOT)));
    }

    private static boolean matchesCategory(String categoryName, List<String> categories) {
        if (categoryName == null || categories == null || categories.isEmpty()) {
            return false;
        }
        String lowerName = categoryName.toLowerCase(Locale.ROOT);
        return categories.stream().filter(category -> category != null && !category.isBlank())
                .map(category -> category.toLowerCase(Locale.ROOT))
                .anyMatch(category -> lowerName.equals(category) || lowerName.contains(category)
                        || category.contains(lowerName));
    }

    private record ScoredProduct(ProductView product, int score, String reason, int originalIndex) {
    }
}
