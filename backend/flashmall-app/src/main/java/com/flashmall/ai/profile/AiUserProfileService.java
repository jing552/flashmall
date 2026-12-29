package com.flashmall.ai.profile;

import com.flashmall.ai.profile.AiUserProfileView.PreferredAddressView;
import com.flashmall.ai.tool.AiToolSupport;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.user.service.AddressService;
import com.flashmall.user.vo.AddressView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class AiUserProfileService {

    private static final int MAX_LIST_ITEMS = 10;
    private static final int MAX_ITEM_LENGTH = 40;
    private static final int MAX_TEXT_LENGTH = 500;
    private static final Set<String> STYLES = Set.of("CONCISE", "BALANCED", "DETAILED");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999.99");

    private final AiUserProfileStore store;
    private final AddressService addressService;

    public AiUserProfileService(AiUserProfileStore store, AddressService addressService) {
        this.store = store;
        this.addressService = addressService;
    }

    public AiUserProfileView get(long userId) {
        AiUserProfile profile = store.findByUserId(userId).orElseGet(() -> emptyProfile(userId));
        return toView(userId, profile);
    }

    public AiUserProfileView update(long userId, AiUserProfileRequest request) {
        List<String> categories = normalizeList(request == null ? null : request.preferredCategories(), "偏好分类");
        List<String> brands = normalizeList(request == null ? null : request.preferredBrands(), "偏好品牌");
        BigDecimal budgetMin = normalizeAmount(request == null ? null : request.budgetMin(), "最低预算");
        BigDecimal budgetMax = normalizeAmount(request == null ? null : request.budgetMax(), "最高预算");
        if (budgetMin != null && budgetMax != null && budgetMin.compareTo(budgetMax) > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "最低预算不能高于最高预算");
        }
        String style = normalizeStyle(request == null ? null : request.communicationStyle());
        String specs = normalizeText(request == null ? null : request.preferredSpecs(), "偏好规格");
        String afterSales = normalizeText(request == null ? null : request.afterSalesPreference(), "售后偏好");
        Long addressId = request == null ? null : request.preferredAddressId();
        if (addressId != null) {
            boolean owned = addressService.list(userId).stream().anyMatch(address -> addressId.equals(address.id()));
            if (!owned) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "所选收货地址不存在，请重新选择");
            }
        }
        store.upsert(new AiUserProfile(userId, categories, budgetMin, budgetMax, brands,
                specs, style, afterSales, addressId, null));
        return get(userId);
    }

    public void clear(long userId) {
        store.deleteByUserId(userId);
    }

    private AiUserProfileView toView(long userId, AiUserProfile profile) {
        PreferredAddressView addressView = null;
        if (profile.preferredAddressId() != null) {
            AddressView address = addressService.list(userId).stream()
                    .filter(item -> profile.preferredAddressId().equals(item.id()))
                    .findFirst()
                    .orElse(null);
            if (address != null) {
                addressView = new PreferredAddressView(
                        address.id(),
                        address.tag(),
                        address.receiverName(),
                        AiToolSupport.maskPhone(address.receiverPhone()),
                        AiToolSupport.maskAddress(address.receiverAddress()));
            }
        }
        boolean configured = !profile.preferredCategories().isEmpty()
                || !profile.preferredBrands().isEmpty()
                || profile.budgetMin() != null
                || profile.budgetMax() != null
                || !profile.preferredSpecs().isBlank()
                || !profile.afterSalesPreference().isBlank()
                || !"BALANCED".equals(profile.communicationStyle())
                || addressView != null;
        return new AiUserProfileView(
                configured,
                profile.preferredCategories(),
                profile.budgetMin(),
                profile.budgetMax(),
                profile.preferredBrands(),
                profile.preferredSpecs(),
                profile.communicationStyle(),
                profile.afterSalesPreference(),
                addressView == null ? null : addressView.id(),
                addressView,
                profile.updatedAt());
    }

    private static AiUserProfile emptyProfile(long userId) {
        return new AiUserProfile(userId, List.of(), null, null, List.of(),
                "", "BALANCED", "", null, null);
    }

    private static List<String> normalizeList(List<String> values, String label) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null) {
                continue;
            }
            String item = value.trim();
            if (item.isEmpty()) {
                continue;
            }
            if (item.length() > MAX_ITEM_LENGTH) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        label + "单项不能超过 " + MAX_ITEM_LENGTH + " 个字符");
            }
            result.add(item);
        }
        if (result.size() > MAX_LIST_ITEMS) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    label + "最多填写 " + MAX_LIST_ITEMS + " 项");
        }
        return new ArrayList<>(result);
    }

    private static BigDecimal normalizeAmount(BigDecimal value, String label) {
        if (value == null) {
            return null;
        }
        if (value.signum() < 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, label + "不能为负数");
        }
        if (value.compareTo(MAX_AMOUNT) > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, label + "不能超过 " + MAX_AMOUNT);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String normalizeStyle(String value) {
        if (value == null || value.isBlank()) {
            return "BALANCED";
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!STYLES.contains(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的沟通风格: " + value);
        }
        return normalized;
    }

    private static String normalizeText(String value, String label) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        if (normalized.length() > MAX_TEXT_LENGTH) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    label + "不能超过 " + MAX_TEXT_LENGTH + " 个字符");
        }
        return normalized;
    }
}
