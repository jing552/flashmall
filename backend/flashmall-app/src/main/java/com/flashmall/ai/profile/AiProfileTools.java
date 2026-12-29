package com.flashmall.ai.profile;

import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.ai.profile.AiUserProfileView.PreferredAddressView;
import com.flashmall.ai.tool.AiToolSupport;
import io.agentscope.core.tool.Tool;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AiProfileTools {

    private final AiUserProfileService profileService;
    private final AiToolSupport support;

    public AiProfileTools(AiUserProfileService profileService, AiToolSupport support) {
        this.profileService = profileService;
        this.support = support;
    }

    @Tool(name = "get_user_profile",
            description = "查询当前登录用户主动设置的 AI 偏好画像（偏好分类、预算区间、偏好品牌/规格、沟通风格、"
                    + "售后偏好、常用收货地址脱敏信息）。当用户要求商品推荐、预算/品牌筛选、个性化建议或询问自己偏好时调用；"
                    + "未设置时返回默认空画像，不要编造。",
            readOnly = true, concurrencySafe = true)
    public String getUserProfile(AiTurnContext turnContext) {
        return support.read(turnContext, "get_user_profile", () -> {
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
}
