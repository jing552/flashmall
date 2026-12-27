package com.flashmall.coupon.service;

import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.dto.CouponSaveRequest;
import com.flashmall.coupon.entity.Coupon;
import com.flashmall.coupon.enums.CouponScopeType;
import com.flashmall.product.entity.Category;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.CategoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Shared coupon scope parsing, name resolution and request/rule validation.
 */
@Component
public class CouponScopeSupport {

    private final CategoryMapper categoryMapper;
    private final ProductMapper productMapper;
    private final ShopMapper shopMapper;

    public CouponScopeSupport(CategoryMapper categoryMapper, ProductMapper productMapper,
                              ShopMapper shopMapper) {
        this.categoryMapper = categoryMapper;
        this.productMapper = productMapper;
        this.shopMapper = shopMapper;
    }

    public CouponScopeType parseScope(String value) {
        return CouponScopeType.parse(value);
    }

    public CouponScopeType scopeTypeOf(Coupon coupon) {
        try {
            return CouponScopeType.parse(coupon.getScopeType());
        } catch (BusinessException ex) {
            return CouponScopeType.ALL;
        }
    }

    public Long scopeIdOf(Coupon coupon) {
        return scopeTypeOf(coupon) == CouponScopeType.ALL ? null : coupon.getScopeId();
    }

    public void validateRequestScope(CouponSaveRequest request) {
        CouponScopeType scope = parseScope(request.scopeType());
        if (scope == CouponScopeType.ALL) {
            return;
        }
        String label = scopeLabel(scope);
        if (request.scopeId() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择优惠券适用的" + label);
        }
        boolean exists = switch (scope) {
            case CATEGORY -> categoryMapper.selectById(request.scopeId()) != null;
            case PRODUCT -> productMapper.selectById(request.scopeId()) != null;
            case SHOP -> shopMapper.selectById(request.scopeId()) != null;
            default -> true;
        };
        if (!exists) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "所选适用" + label + "不存在，请重新选择");
        }
    }

    public void validateLockedRuleFields(Coupon existing, CouponSaveRequest request) {
        CouponScopeType requestedScope = parseScope(request.scopeType());
        Long requestedScopeId = requestedScope == CouponScopeType.ALL ? null : request.scopeId();
        boolean unchanged = scopeTypeOf(existing) == requestedScope
                && Objects.equals(scopeIdOf(existing), requestedScopeId)
                && Boolean.TRUE.equals(existing.getStackable()) == Boolean.TRUE.equals(request.stackable())
                && Boolean.TRUE.equals(existing.getExcludeSeckill()) == Boolean.TRUE.equals(request.excludeSeckill());
        if (!unchanged) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "优惠券已被领取，适用范围、叠加与秒杀设置不可修改，请新建优惠券");
        }
    }

    public Map<Long, String> resolveScopeNames(List<Coupon> coupons) {
        if (coupons == null || coupons.isEmpty()) {
            return Map.of();
        }
        Set<Long> categoryIds = new HashSet<>();
        Set<Long> productIds = new HashSet<>();
        Set<Long> shopIds = new HashSet<>();
        for (Coupon coupon : coupons) {
            Long scopeId = coupon.getScopeId();
            if (scopeId == null) {
                continue;
            }
            switch (scopeTypeOf(coupon)) {
                case CATEGORY -> categoryIds.add(scopeId);
                case PRODUCT -> productIds.add(scopeId);
                case SHOP -> shopIds.add(scopeId);
                default -> {
                }
            }
        }
        Map<Long, String> categoryNames = categoryIds.isEmpty() ? Map.of()
                : categoryMapper.selectByIds(categoryIds).stream()
                        .collect(Collectors.toMap(Category::getId, Category::getName));
        Map<Long, String> productNames = productIds.isEmpty() ? Map.of()
                : productMapper.selectByIds(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Product::getName));
        Map<Long, String> shopNames = shopIds.isEmpty() ? Map.of()
                : shopMapper.selectByIds(shopIds).stream()
                        .collect(Collectors.toMap(Shop::getId, Shop::getName));
        Map<Long, String> result = new HashMap<>();
        for (Coupon coupon : coupons) {
            CouponScopeType scope = scopeTypeOf(coupon);
            Long scopeId = coupon.getScopeId();
            String name = switch (scope) {
                case ALL -> "全场通用";
                case CATEGORY -> {
                    String n = scopeId == null ? null : categoryNames.get(scopeId);
                    yield n == null ? "指定分类" : "分类：" + n;
                }
                case PRODUCT -> {
                    String n = scopeId == null ? null : productNames.get(scopeId);
                    yield n == null ? "指定商品" : "商品：" + n;
                }
                case SHOP -> {
                    String n = scopeId == null ? null : shopNames.get(scopeId);
                    yield n == null ? "指定店铺" : "店铺：" + n;
                }
            };
            result.put(coupon.getId(), name);
        }
        return result;
    }

    private static String scopeLabel(CouponScopeType scope) {
        return switch (scope) {
            case CATEGORY -> "分类";
            case PRODUCT -> "商品";
            case SHOP -> "店铺";
            default -> "";
        };
    }
}
