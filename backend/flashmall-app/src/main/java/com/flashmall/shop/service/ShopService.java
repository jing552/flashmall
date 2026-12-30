package com.flashmall.shop.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.shop.SellerProperties;
import com.flashmall.shop.dto.SellerCreateRequest;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import com.flashmall.shop.vo.SellerView;
import com.flashmall.shop.vo.ShopPublicView;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShopService {

    public static final String ROLE_SELLER = "SELLER";
    public static final String STATUS_ACTIVE = "ACTIVE";

    private final ShopMapper shopMapper;
    private final UserMapper userMapper;
    private final ProductMapper productMapper;
    private final PasswordEncoder passwordEncoder;
    private final SellerProperties sellerProperties;

    public ShopService(ShopMapper shopMapper, UserMapper userMapper, ProductMapper productMapper,
                       PasswordEncoder passwordEncoder, SellerProperties sellerProperties) {
        this.shopMapper = shopMapper;
        this.userMapper = userMapper;
        this.productMapper = productMapper;
        this.passwordEncoder = passwordEncoder;
        this.sellerProperties = sellerProperties;
    }

    public Shop requireDefaultSellerShop() {
        String username = sellerProperties.username();
        User seller = username == null || username.isBlank() ? null
                : userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username.trim()));
        Shop shop = seller == null ? null
                : shopMapper.selectOne(Wrappers.<Shop>lambdaQuery().eq(Shop::getSellerUserId, seller.getId()));
        if (shop == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "平台默认卖家店铺不存在");
        }
        return shop;
    }

    public Shop requireShopBySellerId(Long sellerUserId) {
        Shop shop = shopMapper.selectOne(Wrappers.<Shop>lambdaQuery()
                .eq(Shop::getSellerUserId, sellerUserId));
        if (shop == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "店铺不存在");
        }
        return shop;
    }

    @Transactional
    public Shop updateReturnAddress(Long sellerUserId, String returnAddress) {
        Shop shop = requireShopBySellerId(sellerUserId);
        shop.setReturnAddress(returnAddress == null ? "" : returnAddress.trim());
        shop.setUpdatedAt(LocalDateTime.now());
        shopMapper.updateById(shop);
        return shop;
    }

    @Transactional
    public Shop updateSettings(Long sellerUserId, com.flashmall.shop.dto.SellerShopSettingsRequest request) {
        Shop shop = requireShopBySellerId(sellerUserId);
        if (request == null) {
            return shop;
        }
        if (request.logoUrl() != null) {
            shop.setLogoUrl(request.logoUrl().trim());
        }
        if (request.description() != null) {
            shop.setDescription(request.description().trim());
        }
        if (request.announcement() != null) {
            shop.setAnnouncement(request.announcement().trim());
        }
        if (request.returnAddress() != null) {
            shop.setReturnAddress(request.returnAddress().trim());
        }
        if (request.lowStockThreshold() != null) {
            shop.setLowStockThreshold(request.lowStockThreshold());
        }
        shop.setUpdatedAt(LocalDateTime.now());
        shopMapper.updateById(shop);
        return shop;
    }

    public Shop requireShop(Long shopId) {
        Shop shop = shopMapper.selectById(shopId);
        if (shop == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "店铺不存在");
        }
        return shop;
    }

    public ShopPublicView publicView(Long shopId) {
        Shop shop = shopMapper.selectById(shopId);
        if (shop == null || !STATUS_ACTIVE.equals(shop.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "店铺不存在");
        }
        Long productCount = productMapper.selectCount(Wrappers.<Product>lambdaQuery()
                .eq(Product::getShopId, shopId)
                .eq(Product::getStatus, ProductStatus.ON_SALE.name()));
        return new ShopPublicView(
                shop.getId(),
                shop.getName(),
                shop.getDescription() == null ? "" : shop.getDescription(),
                shop.getLogoUrl() == null ? "" : shop.getLogoUrl(),
                shop.getAnnouncement() == null ? "" : shop.getAnnouncement(),
                productCount == null ? 0 : productCount.intValue());
    }

    public List<ShopPublicView> publicList(String keyword) {
        String normalized = keyword == null ? "" : keyword.trim();
        List<Shop> shops = shopMapper.selectList(Wrappers.<Shop>lambdaQuery()
                .eq(Shop::getStatus, STATUS_ACTIVE)
                .and(!normalized.isEmpty(), wrapper -> wrapper
                        .like(Shop::getName, normalized)
                        .or()
                        .like(Shop::getDescription, normalized))
                .orderByAsc(Shop::getId));
        if (shops.isEmpty()) {
            return List.of();
        }
        List<Long> shopIds = shops.stream().map(Shop::getId).toList();
        Map<Long, Long> counts = productMapper.selectList(Wrappers.<Product>lambdaQuery()
                        .in(Product::getShopId, shopIds)
                        .eq(Product::getStatus, ProductStatus.ON_SALE.name()))
                .stream()
                .collect(Collectors.groupingBy(Product::getShopId, Collectors.counting()));
        return shops.stream()
                .map(shop -> new ShopPublicView(
                        shop.getId(),
                        shop.getName(),
                        shop.getDescription() == null ? "" : shop.getDescription(),
                        shop.getLogoUrl() == null ? "" : shop.getLogoUrl(),
                        shop.getAnnouncement() == null ? "" : shop.getAnnouncement(),
                        counts.getOrDefault(shop.getId(), 0L).intValue()))
                .sorted(Comparator.comparingInt(ShopPublicView::productCount).reversed()
                        .thenComparing(ShopPublicView::id))
                .toList();
    }

    /**
     * Creates the default shop for a pre-provisioned seller/admin account. Safe to call on every startup.
     */
    public Shop ensureShop(Long sellerUserId, String preferredName, String description) {
        Shop existing = shopMapper.selectOne(Wrappers.<Shop>lambdaQuery()
                .eq(Shop::getSellerUserId, sellerUserId));
        if (existing != null) {
            return existing;
        }
        String baseName = truncate(preferredName == null || preferredName.isBlank()
                ? "店铺" + sellerUserId
                : preferredName.trim(), 50);
        Shop shop = new Shop();
        shop.setSellerUserId(sellerUserId);
        shop.setName(baseName);
        shop.setDescription(description == null ? "" : description.trim());
        shop.setStatus(STATUS_ACTIVE);
        shop.setCreatedAt(LocalDateTime.now());
        shop.setUpdatedAt(LocalDateTime.now());
        try {
            shopMapper.insert(shop);
            return shop;
        } catch (DuplicateKeyException ex) {
            String suffix = "-" + sellerUserId;
            String fallbackName = truncate(baseName, 50 - suffix.length()) + suffix;
            shop.setName(fallbackName);
            shopMapper.insert(shop);
            return shop;
        }
    }

    @Transactional
    public SellerView createSeller(SellerCreateRequest request) {
        String username = request.username().trim();
        String shopName = request.shopName().trim();
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getUsername, username)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该账号已被注册，请直接登录或更换账号");
        }
        if (userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getPhone, username)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该账号已被使用，请更换账号");
        }
        if (shopMapper.selectCount(Wrappers.<Shop>lambdaQuery().eq(Shop::getName, shopName)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "店铺名称已存在");
        }
        User seller = new User();
        seller.setUsername(username);
        seller.setPasswordHash(passwordEncoder.encode(request.password()));
        String nickname = request.nickname() == null || request.nickname().isBlank()
                ? username
                : request.nickname().trim();
        seller.setNickname(nickname);
        seller.setRole(ROLE_SELLER);
        seller.setCreatedAt(LocalDateTime.now());
        seller.setUpdatedAt(LocalDateTime.now());
        try {
            userMapper.insert(seller);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "该账号已被注册，请直接登录或更换账号");
        }

        String description = request.description() == null ? "" : request.description().trim();
        Shop shop = ensureShopInTransaction(seller.getId(), shopName, description);
        return toView(seller, shop, 0L);
    }

    private Shop ensureShopInTransaction(Long sellerUserId, String shopName, String description) {
        Shop shop = new Shop();
        shop.setSellerUserId(sellerUserId);
        shop.setName(shopName);
        shop.setDescription(description);
        shop.setStatus(STATUS_ACTIVE);
        shop.setCreatedAt(LocalDateTime.now());
        shop.setUpdatedAt(LocalDateTime.now());
        try {
            shopMapper.insert(shop);
            return shop;
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "店铺名称已存在");
        }
    }

    @Transactional(readOnly = true)
    public PageResult<SellerView> pageSellers(long page, long size, String keyword) {
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Page<User> result = userMapper.selectPage(new Page<>(page, size), Wrappers.<User>lambdaQuery()
                .eq(User::getRole, ROLE_SELLER)
                .and(!normalizedKeyword.isEmpty(), wrapper -> wrapper
                        .like(User::getUsername, normalizedKeyword)
                        .or()
                        .like(User::getNickname, normalizedKeyword))
                .orderByDesc(User::getId));
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        List<Long> userIds = result.getRecords().stream().map(User::getId).toList();
        Map<Long, Shop> shopsBySeller = shopMapper.selectList(Wrappers.<Shop>lambdaQuery()
                        .in(Shop::getSellerUserId, userIds)).stream()
                .collect(Collectors.toMap(Shop::getSellerUserId, Function.identity()));
        List<Long> shopIds = shopsBySeller.values().stream().map(Shop::getId).toList();
        Map<Long, Long> productCounts = shopIds.isEmpty()
                ? Map.of()
                : productMapper.selectList(Wrappers.<Product>lambdaQuery()
                                .select(Product::getShopId)
                                .in(Product::getShopId, shopIds)).stream()
                        .collect(Collectors.groupingBy(Product::getShopId, Collectors.counting()));
        List<SellerView> views = result.getRecords().stream()
                .map(user -> {
                    Shop shop = shopsBySeller.get(user.getId());
                    return toView(user, shop, shop == null ? 0L : productCounts.getOrDefault(shop.getId(), 0L));
                })
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    private static SellerView toView(User seller, Shop shop, long productCount) {
        return new SellerView(
                seller.getId(),
                seller.getUsername(),
                seller.getNickname(),
                shop == null ? null : shop.getId(),
                shop == null ? "" : shop.getName(),
                shop == null ? "" : shop.getDescription(),
                shop == null ? "" : shop.getStatus(),
                productCount,
                seller.getCreatedAt());
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
