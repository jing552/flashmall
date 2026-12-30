package com.flashmall.product.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.notification.entity.Notification;
import com.flashmall.notification.mapper.NotificationMapper;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.product.entity.Product;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class LowStockAlertService {

    private static final int DEFAULT_THRESHOLD = 10;

    private final ProductSkuMapper skuMapper;
    private final ProductMapper productMapper;
    private final ShopMapper shopMapper;
    private final NotificationMapper notificationMapper;
    private final NotificationService notificationService;

    public LowStockAlertService(ProductSkuMapper skuMapper, ProductMapper productMapper,
                                ShopMapper shopMapper, NotificationMapper notificationMapper,
                                NotificationService notificationService) {
        this.skuMapper = skuMapper;
        this.productMapper = productMapper;
        this.shopMapper = shopMapper;
        this.notificationMapper = notificationMapper;
        this.notificationService = notificationService;
    }

    public void checkSkus(Collection<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return;
        }
        List<ProductSku> skus = skuMapper.selectByIds(new LinkedHashSet<>(skuIds));
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        for (ProductSku sku : skus) {
            if (!Boolean.TRUE.equals(sku.getEnabled()) || sku.getProductId() == null) {
                continue;
            }
            Product product = productMapper.selectById(sku.getProductId());
            if (product == null || product.getShopId() == null) {
                continue;
            }
            Shop shop = shopMapper.selectById(product.getShopId());
            if (shop == null || shop.getSellerUserId() == null) {
                continue;
            }
            int threshold = shop.getLowStockThreshold() == null
                    ? DEFAULT_THRESHOLD : shop.getLowStockThreshold();
            int stock = sku.getStock() == null ? 0 : sku.getStock();
            if (stock > threshold) {
                continue;
            }
            Long recent = notificationMapper.selectCount(Wrappers.<Notification>lambdaQuery()
                    .eq(Notification::getUserId, shop.getSellerUserId())
                    .eq(Notification::getType, NotificationService.TYPE_LOW_STOCK)
                    .eq(Notification::getBizId, sku.getId())
                    .ge(Notification::getCreatedAt, since));
            if (recent != null && recent > 0) {
                continue;
            }
            notificationService.notifyLowStock(shop.getSellerUserId(), shop.getName(),
                    product.getName(), sku.getSpecSummary(), stock, threshold, sku.getId());
        }
    }

    public void checkProduct(Long productId) {
        if (productId == null) {
            return;
        }
        List<ProductSku> skus = skuMapper.selectList(Wrappers.<ProductSku>lambdaQuery()
                .eq(ProductSku::getProductId, productId)
                .eq(ProductSku::getEnabled, true));
        checkSkus(skus.stream().map(ProductSku::getId).toList());
    }
}
