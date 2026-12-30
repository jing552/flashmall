package com.flashmall.product.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.product.dto.SkuSaveRequest;
import com.flashmall.product.dto.SkuSpecRequest;
import com.flashmall.product.entity.Inventory;
import com.flashmall.product.entity.Product;
import com.flashmall.product.entity.ProductSku;
import com.flashmall.product.mapper.InventoryMapper;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.mapper.ProductSkuMapper;
import com.flashmall.product.vo.InventoryView;
import com.flashmall.product.vo.ProductSkuView;
import com.flashmall.product.vo.SkuSpecView;
import com.flashmall.product.vo.SkuStockView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns SKU definitions and per-SKU stock/inventory behaviour.
 *
 * <p>{@code product_skus.stock} is the authoritative stock. The legacy product-level
 * {@code inventory.stock} row is kept in sync as the sum of enabled SKUs, and Redis stock keys are
 * keyed by SKU id so reservations for different specifications never interfere with each other.
 */
@Service
public class ProductSkuService {

    private static final String DEFAULT_SUMMARY = "默认规格";
    private static final int MAX_SKUS_PER_PRODUCT = 50;
    private static final int MAX_SPECS_PER_SKU = 5;
    private static final TypeReference<List<SkuSpecView>> SPEC_LIST_TYPE = new TypeReference<>() {
    };

    private final ProductSkuMapper skuMapper;
    private final ProductMapper productMapper;
    private final InventoryMapper inventoryMapper;
    private final StockService stockService;
    private final ObjectMapper objectMapper;
    private final LowStockAlertService lowStockAlertService;

    public ProductSkuService(ProductSkuMapper skuMapper, ProductMapper productMapper,
                             InventoryMapper inventoryMapper, StockService stockService,
                             ObjectMapper objectMapper, LowStockAlertService lowStockAlertService) {
        this.skuMapper = skuMapper;
        this.productMapper = productMapper;
        this.inventoryMapper = inventoryMapper;
        this.stockService = stockService;
        this.objectMapper = objectMapper;
        this.lowStockAlertService = lowStockAlertService;
    }

    public List<ProductSku> listEnabledByProductIds(Collection<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) {
            return List.of();
        }
        return skuMapper.selectList(Wrappers.<ProductSku>lambdaQuery()
                .in(ProductSku::getProductId, new HashSet<>(productIds))
                .eq(ProductSku::getEnabled, true)
                .orderByAsc(ProductSku::getProductId)
                .orderByAsc(ProductSku::getId));
    }

    public List<ProductSku> listEnabledByProductId(Long productId) {
        if (productId == null) {
            return List.of();
        }
        return listEnabledByProductIds(List.of(productId));
    }

    public Map<Long, List<ProductSkuView>> viewsByProductIds(Collection<Long> productIds) {
        List<ProductSku> skus = listEnabledByProductIds(productIds);
        if (skus.isEmpty()) {
            return Map.of();
        }
        return skus.stream()
                .map(this::toView)
                .collect(Collectors.groupingBy(ProductSkuView::productId, LinkedHashMap::new,
                        Collectors.toList()));
    }

    public List<ProductSkuView> viewsByProductId(Long productId) {
        return listEnabledByProductId(productId).stream().map(this::toView).toList();
    }

    public ProductSkuView toView(ProductSku sku) {
        return buildView(sku, parseSpecs(sku));
    }

    private ProductSkuView buildView(ProductSku sku, List<SkuSpecView> specs) {
        return new ProductSkuView(
                sku.getId(),
                sku.getProductId(),
                specs,
                sku.getSpecSummary() == null || sku.getSpecSummary().isBlank()
                        ? DEFAULT_SUMMARY
                        : sku.getSpecSummary(),
                sku.getPrice(),
                sku.getStock() == null ? 0 : sku.getStock(),
                sku.getImageUrl() == null ? "" : sku.getImageUrl(),
                Boolean.TRUE.equals(sku.getEnabled()));
    }

    public ProductSku requireEnabledSku(Long skuId) {
        ProductSku sku = skuId == null ? null : skuMapper.selectById(skuId);
        if (sku == null || !Boolean.TRUE.equals(sku.getEnabled())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品规格不存在或已下架，请刷新后重试");
        }
        return sku;
    }

    public ProductSku resolveSku(Long productId, Long skuId) {
        if (skuId != null) {
            ProductSku sku = skuMapper.selectById(skuId);
            if (sku == null || !Boolean.TRUE.equals(sku.getEnabled())
                    || !sku.getProductId().equals(productId)) {
                throw new BusinessException(ErrorCode.CONFLICT, "所选商品规格不存在或已下架，请刷新后重试");
            }
            return sku;
        }
        List<ProductSku> skus = listEnabledByProductId(productId);
        if (skus.isEmpty()) {
            throw new BusinessException(ErrorCode.CONFLICT, "该商品暂无可选规格，请选择其他商品");
        }
        return skus.get(0);
    }

    public List<SkuSpecView> parseSpecs(ProductSku sku) {
        String raw = sku.getSpecValues();
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<SkuSpecView> specs = objectMapper.readValue(raw, SPEC_LIST_TYPE);
            return specs == null ? List.of() : specs;
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    public boolean isDefaultSku(ProductSku sku) {
        return parseSpecs(sku).isEmpty();
    }

    public String displayName(String productName, ProductSku sku) {
        if (sku == null || isDefaultSku(sku)) {
            return productName;
        }
        return productName + "（" + sku.getSpecSummary() + "）";
    }

    @Transactional
    public void replaceSkus(Product product, List<SkuSaveRequest> requests) {
        List<NormalizedSku> incoming = normalizeSkus(requests);
        Long productId = product.getId();
        LocalDateTime now = LocalDateTime.now();
        List<ProductSku> existing = skuMapper.selectList(Wrappers.<ProductSku>lambdaQuery()
                .eq(ProductSku::getProductId, productId)
                .orderByAsc(ProductSku::getId));
        Map<String, ProductSku> existingByKey = new LinkedHashMap<>();
        for (ProductSku sku : existing) {
            String key = canonicalKey(parseSpecs(sku));
            ProductSku current = existingByKey.get(key);
            if (current == null
                    || (!Boolean.TRUE.equals(current.getEnabled()) && Boolean.TRUE.equals(sku.getEnabled()))) {
                existingByKey.put(key, sku);
            }
        }
        // Upgrading a legacy single-SKU product to multi-SKU: reuse the old default SKU row for
        // the first incoming combination so active seckill activities/cart references stay valid.
        ProductSku legacyDefault = existingByKey.remove("");
        if (legacyDefault != null) {
            for (NormalizedSku sku : incoming) {
                if (!existingByKey.containsKey(sku.key())) {
                    existingByKey.put(sku.key(), legacyDefault);
                    break;
                }
            }
        }

        Set<Long> retainedIds = new HashSet<>();
        List<ProductSku> touched = new ArrayList<>();
        for (NormalizedSku normalized : incoming) {
            ProductSku sku = existingByKey.get(normalized.key());
            boolean inserted = sku == null;
            if (inserted) {
                sku = new ProductSku();
                sku.setProductId(productId);
                sku.setCreatedAt(now);
            }
            sku.setSpecValues(serializeSpecs(normalized.specs()));
            sku.setSpecSummary(normalized.specSummary());
            sku.setPrice(normalized.price());
            sku.setStock(normalized.stock());
            sku.setImageUrl(normalized.imageUrl());
            sku.setEnabled(true);
            sku.setUpdatedAt(now);
            if (inserted) {
                skuMapper.insert(sku);
            } else {
                skuMapper.updateById(sku);
            }
            retainedIds.add(sku.getId());
            touched.add(sku);
        }

        for (ProductSku sku : existing) {
            if (Boolean.TRUE.equals(sku.getEnabled()) && !retainedIds.contains(sku.getId())) {
                sku.setEnabled(false);
                sku.setUpdatedAt(now);
                skuMapper.updateById(sku);
                touched.add(sku);
            }
        }

        BigDecimal minPrice = incoming.stream().map(NormalizedSku::price).min(BigDecimal::compareTo)
                .orElse(product.getPrice());
        product.setPrice(minPrice);
        product.setUpdatedAt(now);
        productMapper.update(null, Wrappers.<Product>lambdaUpdate()
                .eq(Product::getId, productId)
                .set(Product::getPrice, minPrice)
                .set(Product::getUpdatedAt, now));
        syncInventoryInternal(productId);
        for (ProductSku sku : touched) {
            stockService.setStockAfterCommit(sku.getId(), sku.getStock() == null ? 0 : sku.getStock());
        }
        lowStockAlertService.checkSkus(touched.stream().map(ProductSku::getId).toList());
    }

    @Transactional
    public void applyLegacyPrice(Product product, BigDecimal price) {
        List<ProductSku> enabled = listEnabledByProductId(product.getId());
        if (enabled.isEmpty()) {
            return;
        }
        if (enabled.size() == 1) {
            ProductSku sku = enabled.get(0);
            sku.setPrice(price);
            sku.setUpdatedAt(LocalDateTime.now());
            skuMapper.updateById(sku);
        }
        BigDecimal minPrice = skuMapper.minEnabledPrice(product.getId());
        if (minPrice == null) {
            minPrice = price;
        }
        product.setPrice(minPrice);
        productMapper.update(null, Wrappers.<Product>lambdaUpdate()
                .eq(Product::getId, product.getId())
                .set(Product::getPrice, minPrice));
    }

    @Transactional
    public SkuStockView updateSkuStock(Long productId, Long skuId, int stock) {
        ProductSku sku = skuId == null ? null : skuMapper.selectById(skuId);
        if (sku == null || !productId.equals(sku.getProductId()) || !Boolean.TRUE.equals(sku.getEnabled())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品规格不存在或已下架，请刷新后重试");
        }
        sku.setStock(stock);
        sku.setUpdatedAt(LocalDateTime.now());
        skuMapper.updateById(sku);
        syncInventoryInternal(productId);
        stockService.setStockAfterCommit(skuId, stock);
        lowStockAlertService.checkSkus(List.of(skuId));
        return new SkuStockView(productId, skuId, stock, skuMapper.sumEnabledStock(productId));
    }

    @Transactional
    public InventoryView updateTotalInventory(Long productId, int targetStock) {
        List<ProductSku> enabled = listEnabledByProductId(productId);
        if (enabled.isEmpty()) {
            throw new BusinessException(ErrorCode.CONFLICT, "商品暂无可售规格，请先补充规格后再调整库存");
        }
        int current = enabled.stream().mapToInt(sku -> sku.getStock() == null ? 0 : sku.getStock()).sum();
        int delta = targetStock - current;
        List<ProductSku> changed = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        if (delta > 0) {
            ProductSku first = enabled.get(0);
            first.setStock((first.getStock() == null ? 0 : first.getStock()) + delta);
            first.setUpdatedAt(now);
            changed.add(first);
        } else if (delta < 0) {
            int remaining = -delta;
            for (int i = enabled.size() - 1; i >= 0 && remaining > 0; i--) {
                ProductSku sku = enabled.get(i);
                int stock = sku.getStock() == null ? 0 : sku.getStock();
                int reduce = Math.min(stock, remaining);
                if (reduce > 0) {
                    sku.setStock(stock - reduce);
                    sku.setUpdatedAt(now);
                    remaining -= reduce;
                    changed.add(sku);
                }
            }
        }
        for (ProductSku sku : changed) {
            skuMapper.updateById(sku);
        }
        syncInventoryInternal(productId);
        for (ProductSku sku : changed) {
            stockService.setStockAfterCommit(sku.getId(), sku.getStock());
        }
        lowStockAlertService.checkSkus(changed.stream().map(ProductSku::getId).toList());
        return new InventoryView(productId, targetStock);
    }

    public InventoryView getTotalInventory(Long productId) {
        Inventory inventory = inventoryMapper.selectById(productId);
        int stock = inventory == null || inventory.getStock() == null
                ? skuMapper.sumEnabledStock(productId)
                : inventory.getStock();
        return new InventoryView(productId, stock);
    }

    public void syncInventory(Long productId) {
        syncInventoryInternal(productId);
    }

    private void syncInventoryInternal(Long productId) {
        int updated = inventoryMapper.syncStockFromSkus(productId);
        if (updated == 0) {
            Inventory inventory = new Inventory();
            inventory.setProductId(productId);
            inventory.setStock(skuMapper.sumEnabledStock(productId));
            try {
                inventoryMapper.insert(inventory);
            } catch (DuplicateKeyException ignored) {
                inventoryMapper.syncStockFromSkus(productId);
            }
        }
    }

    public Map<Long, Integer> currentProductStocks(Collection<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) {
            return Map.of();
        }
        List<ProductSku> skus = listEnabledByProductIds(productIds);
        if (skus.isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> skuStocks = stockService.currentStocks(
                skus.stream().map(ProductSku::getId).toList());
        Map<Long, Integer> totals = new HashMap<>();
        for (ProductSku sku : skus) {
            totals.merge(sku.getProductId(), skuStocks.getOrDefault(sku.getId(), 0), Integer::sum);
        }
        return totals;
    }

    private List<NormalizedSku> normalizeSkus(List<SkuSaveRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请至少设置一个商品规格");
        }
        if (requests.size() > MAX_SKUS_PER_PRODUCT) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "每个商品最多设置 " + MAX_SKUS_PER_PRODUCT + " 个规格，请精简后再试");
        }
        List<NormalizedSku> result = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (SkuSaveRequest request : requests) {
            if (request == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "规格信息不完整，请检查后重试");
            }
            List<SkuSpecRequest> rawSpecs = request.specs() == null ? List.of() : request.specs();
            if (rawSpecs.size() > MAX_SPECS_PER_SKU) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "单个规格最多包含 " + MAX_SPECS_PER_SKU + " 个属性，请精简后再试");
            }
            List<SkuSpecView> specs = new ArrayList<>();
            Set<String> names = new HashSet<>();
            for (SkuSpecRequest raw : rawSpecs) {
                String name = raw == null || raw.name() == null ? "" : raw.name().trim();
                String value = raw == null || raw.value() == null ? "" : raw.value().trim();
                if (name.isEmpty() || value.isEmpty()) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写完整的规格属性名称和规格值");
                }
                if (name.length() > 20 || value.length() > 40) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "规格名称或规格值过长，请精简后再试");
                }
                if (!names.add(name)) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "同一规格内属性名称不能重复，请调整");
                }
                specs.add(new SkuSpecView(name, value));
            }
            if (request.price() == null || request.price().compareTo(new BigDecimal("0.01")) < 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请填写正确的规格价格（需大于 0）");
            }
            if (request.stock() == null || request.stock() < 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "规格库存不能小于 0，请调整");
            }
            String key = canonicalKey(specs);
            if (!keys.add(key)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "规格组合不能重复，请检查规格值");
            }
            String summary = specs.isEmpty()
                    ? DEFAULT_SUMMARY
                    : specs.stream().map(spec -> spec.name() + "：" + spec.value())
                            .collect(Collectors.joining(" / "));
            String imageUrl = request.imageUrl() == null ? "" : request.imageUrl().trim();
            if (imageUrl.length() > 500) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "规格图片地址不能超过 500 个字符");
            }
            result.add(new NormalizedSku(List.copyOf(specs), summary,
                    request.price().setScale(2, RoundingMode.HALF_UP),
                    request.stock(), imageUrl, key));
        }
        return result;
    }

    private String serializeSpecs(List<SkuSpecView> specs) {
        try {
            return objectMapper.writeValueAsString(specs);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize SKU specs", ex);
        }
    }

    private static String canonicalKey(List<SkuSpecView> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        TreeMap<String, String> sorted = new TreeMap<>();
        for (SkuSpecView spec : specs) {
            sorted.put(spec.name(), spec.value());
        }
        return sorted.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining("\u001F"));
    }

    private record NormalizedSku(List<SkuSpecView> specs, String specSummary, BigDecimal price,
                                 int stock, String imageUrl, String key) {
    }
}
