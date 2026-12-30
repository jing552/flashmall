package com.flashmall.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.flashmall.ai.model.AiHandoffTarget;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AiHandoffService {

    private final ProductMapper productMapper;
    private final ShopMapper shopMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;

    public AiHandoffService(ProductMapper productMapper, ShopMapper shopMapper,
                            OrderMapper orderMapper, OrderItemMapper orderItemMapper) {
        this.productMapper = productMapper;
        this.shopMapper = shopMapper;
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
    }

    public AiHandoffTarget resolve(Long userId, Long productId, Long orderId) {
        if (userId == null) {
            return null;
        }
        if (productId != null) {
            AiHandoffTarget target = fromProduct(productId);
            if (target != null) {
                return target;
            }
        }
        if (orderId != null) {
            Order order = orderMapper.selectById(orderId);
            if (order == null || !userId.equals(order.getUserId())) {
                return null;
            }
            List<OrderItem> items = orderItemMapper.selectList(Wrappers.<OrderItem>lambdaQuery()
                    .eq(OrderItem::getOrderId, orderId)
                    .orderByAsc(OrderItem::getId));
            for (OrderItem item : items) {
                if (item.getProductId() == null) {
                    continue;
                }
                AiHandoffTarget target = fromProduct(item.getProductId());
                if (target != null) {
                    return target;
                }
            }
        }
        return null;
    }

    private AiHandoffTarget fromProduct(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null || product.getShopId() == null
                || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
            return null;
        }
        Shop shop = shopMapper.selectById(product.getShopId());
        if (shop == null || !"ACTIVE".equals(shop.getStatus()) || shop.getSellerUserId() == null) {
            return null;
        }
        return new AiHandoffTarget(product.getId(), shop.getId(), shop.getName());
    }
}
