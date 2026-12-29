package com.flashmall.ai.tool;

import com.flashmall.aftersale.service.OrderReturnService;
import com.flashmall.aftersale.vo.OrderReturnView;
import com.flashmall.ai.model.AiTurnContext;
import com.flashmall.cart.dto.CartItemRequest;
import com.flashmall.cart.service.CartService;
import com.flashmall.cart.vo.CartView;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.coupon.dto.CheckoutCouponItemRequest;
import com.flashmall.coupon.dto.CheckoutCouponPreviewRequest;
import com.flashmall.coupon.dto.ShopCouponSelectionRequest;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.coupon.vo.CheckoutCouponPreviewView;
import com.flashmall.coupon.vo.CheckoutCouponView;
import com.flashmall.coupon.vo.CheckoutShopCouponGroupView;
import com.flashmall.coupon.vo.CouponView;
import com.flashmall.coupon.vo.UserCouponView;
import com.flashmall.favorite.service.FavoriteService;
import com.flashmall.order.dto.CreateOrderRequest;
import com.flashmall.order.dto.OrderItemRequest;
import com.flashmall.order.service.OrderCancellationService;
import com.flashmall.order.service.OrderQueryService;
import com.flashmall.order.service.OrderService;
import com.flashmall.order.service.OrderSubmissionService;
import com.flashmall.order.vo.CreateOrderResponse;
import com.flashmall.order.vo.OrderItemView;
import com.flashmall.order.vo.OrderSubOrderView;
import com.flashmall.order.vo.OrderView;
import com.flashmall.points.service.PointsMallService;
import com.flashmall.points.service.PointsService;
import com.flashmall.product.service.CategoryService;
import com.flashmall.product.service.ProductService;
import com.flashmall.product.vo.ProductSkuView;
import com.flashmall.product.vo.ProductView;
import com.flashmall.user.service.AddressService;
import com.flashmall.user.vo.AddressView;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AiTools {

    private final ProductService productService;
    private final CategoryService categoryService;
    private final CartService cartService;
    private final CouponService couponService;
    private final FavoriteService favoriteService;
    private final PointsService pointsService;
    private final PointsMallService pointsMallService;
    private final AddressService addressService;
    private final OrderQueryService orderQueryService;
    private final OrderReturnService orderReturnService;
    private final OrderSubmissionService orderSubmissionService;
    private final OrderCancellationService orderCancellationService;
    private final OrderService orderService;
    private final AiToolSupport support;

    public AiTools(ProductService productService, CategoryService categoryService, CartService cartService,
                   CouponService couponService, FavoriteService favoriteService, PointsService pointsService,
                   PointsMallService pointsMallService, AddressService addressService,
                   OrderQueryService orderQueryService, OrderReturnService orderReturnService,
                   OrderSubmissionService orderSubmissionService, OrderCancellationService orderCancellationService,
                   OrderService orderService, AiToolSupport support) {
        this.productService = productService;
        this.categoryService = categoryService;
        this.cartService = cartService;
        this.couponService = couponService;
        this.favoriteService = favoriteService;
        this.pointsService = pointsService;
        this.pointsMallService = pointsMallService;
        this.addressService = addressService;
        this.orderQueryService = orderQueryService;
        this.orderReturnService = orderReturnService;
        this.orderSubmissionService = orderSubmissionService;
        this.orderCancellationService = orderCancellationService;
        this.orderService = orderService;
        this.support = support;
    }

    // ==================== Read tools ====================

    @Tool(name = "list_categories", description = "查询商城商品分类列表。只读操作。", readOnly = true, concurrencySafe = true)
    public String listCategories(AiTurnContext ctx) {
        return support.readCached(ctx, "list_categories", () -> categoryService.list().stream()
                .map(c -> mapOf("categoryId", c.id(), "name", c.name()))
                .toList());
    }

    @Tool(name = "search_products", description = "按关键词、分类、店铺、价格区间筛选或推荐在售商品。返回商品ID、名称、价格、店铺、是否有货，不返回精确库存或销量。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String searchProducts(
            @ToolParam(name = "keyword", description = "搜索关键词，可选", required = false) String keyword,
            @ToolParam(name = "categoryId", description = "分类ID，可选", required = false) Long categoryId,
            @ToolParam(name = "shopId", description = "店铺ID，可选", required = false) Long shopId,
            @ToolParam(name = "minPrice", description = "最低价格，可选", required = false) Double minPrice,
            @ToolParam(name = "maxPrice", description = "最高价格，可选", required = false) Double maxPrice,
            @ToolParam(name = "sort", description = "排序：default/sales_desc/newest/price_asc/price_desc，可选", required = false) String sort,
            @ToolParam(name = "limit", description = "返回数量 1-10，默认 5", required = false) Integer limit,
            AiTurnContext ctx) {
        return support.read(ctx, "search_products", () -> {
            int size = limit == null ? 5 : Math.max(1, Math.min(10, limit));
            var page = productService.publicPage(1, size, categoryId, shopId, keyword, sort,
                    decimal(minPrice), decimal(maxPrice), null);
            List<Map<String, Object>> results = new ArrayList<>();
            for (ProductView product : page.records()) {
                Map<String, Object> item = mapOf(
                        "productId", product.id(),
                        "name", product.name(),
                        "price", product.price(),
                        "categoryName", product.categoryName(),
                        "shopId", product.shopId(),
                        "shopName", product.shopName(),
                        "hasStock", product.stock() > 0);
                results.add(item);
                if (ctx != null) {
                    ctx.addLink("查看商品：" + product.name(), "/products/" + product.id());
                }
            }
            return mapOf("total", page.total(), "products", results);
        });
    }

    @Tool(name = "get_product_detail", description = "查询在售商品详情与启用规格（只返回是否有货，不返回精确库存/销量）。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String getProductDetail(@ToolParam(name = "productId", description = "商品ID") Long productId,
                                   AiTurnContext ctx) {
        return support.read(ctx, "get_product_detail", () -> {
            if (productId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供商品ID");
            }
            ProductView product = productService.publicGet(productId);
            if (ctx != null) {
                ctx.addLink("查看商品：" + product.name(), "/products/" + product.id());
            }
            List<Map<String, Object>> skus = product.skus() == null ? List.of() : product.skus().stream()
                    .filter(ProductSkuView::enabled)
                    .map(sku -> mapOf(
                            "skuId", sku.id(),
                            "spec", sku.specSummary(),
                            "price", sku.price(),
                            "available", sku.stock() > 0))
                    .toList();
            return mapOf(
                    "productId", product.id(),
                    "name", product.name(),
                    "description", product.description(),
                    "price", product.price(),
                    "categoryName", product.categoryName(),
                    "shopId", product.shopId(),
                    "shopName", product.shopName(),
                    "hasStock", product.stock() > 0,
                    "skus", skus);
        });
    }

    @Tool(name = "list_claimable_coupons", description = "查询领券中心可领取/已领取的活动优惠券。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listClaimableCoupons(AiTurnContext ctx) {
        return support.read(ctx, "list_claimable_coupons", () -> {
            List<Map<String, Object>> list = couponService.listCampaign(ctx.userId()).stream()
                    .map(this::couponMap)
                    .toList();
            if (ctx != null) {
                ctx.addLink("前往领券中心", "/campaign/year-end");
            }
            return mapOf("coupons", list);
        });
    }

    @Tool(name = "get_points_overview", description = "查询当前用户的积分余额、累计获得/使用、今日签到状态。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String getPointsOverview(AiTurnContext ctx) {
        return support.read(ctx, "get_points_overview", () -> {
            if (ctx != null) {
                ctx.addLink("查看我的积分", "/account/points");
            }
            var overview = pointsService.overview(ctx.userId());
            return mapOf(
                    "balance", overview.balance(),
                    "totalEarned", overview.totalEarned(),
                    "totalSpent", overview.totalSpent(),
                    "orderPointsPerYuan", overview.orderPointsPerYuan(),
                    "checkedToday", overview.checkin() != null && overview.checkin().checkedToday(),
                    "streakDays", overview.checkin() == null ? 0 : overview.checkin().streakDays(),
                    "todayCheckinPoints", overview.checkin() == null ? 0 : overview.checkin().todayPoints());
        });
    }

    @Tool(name = "list_points_ledger", description = "查询当前用户最近积分流水。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listPointsLedger(@ToolParam(name = "limit", description = "返回数量 1-20，默认 10", required = false) Integer limit,
                                   AiTurnContext ctx) {
        return support.read(ctx, "list_points_ledger", () -> {
            int size = limit == null ? 10 : Math.max(1, Math.min(20, limit));
            if (ctx != null) {
                ctx.addLink("查看我的积分", "/account/points");
            }
            var page = pointsService.ledger(ctx.userId(), 1, size);
            List<Map<String, Object>> records = page.records().stream()
                    .map(item -> mapOf(
                            "changeAmount", item.changeAmount(),
                            "balanceAfter", item.balanceAfter(),
                            "bizType", item.bizType(),
                            "description", item.description(),
                            "createdAt", item.createdAt()))
                    .toList();
            return mapOf("total", page.total(), "records", records);
        });
    }

    @Tool(name = "list_points_redemptions", description = "查询当前用户积分兑换记录。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listPointsRedemptions(
            @ToolParam(name = "limit", description = "返回数量 1-20，默认 10", required = false) Integer limit,
            AiTurnContext ctx) {
        return support.read(ctx, "list_points_redemptions", () -> {
            int size = limit == null ? 10 : Math.max(1, Math.min(20, limit));
            if (ctx != null) {
                ctx.addLink("查看我的积分", "/account/points");
            }
            var page = pointsMallService.myRedemptions(ctx.userId(), 1, size);
            List<Map<String, Object>> records = page.records().stream()
                    .map(item -> mapOf(
                            "redemptionId", item.id(),
                            "rewardName", item.rewardName(),
                            "rewardType", item.rewardType(),
                            "pointsCost", item.pointsCost(),
                            "status", item.status(),
                            "createdAt", item.createdAt()))
                    .toList();
            return mapOf("total", page.total(), "records", records);
        });
    }

    @Tool(name = "list_my_coupons", description = "查询当前用户的优惠券（可按状态筛选 UNUSED/USED/EXPIRED）。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listMyCoupons(@ToolParam(name = "status", description = "状态筛选：UNUSED/USED/EXPIRED，可选", required = false) String status,
                                @ToolParam(name = "limit", description = "返回数量 1-20，默认 10", required = false) Integer limit,
                                AiTurnContext ctx) {
        return support.read(ctx, "list_my_coupons", () -> {
            int size = limit == null ? 10 : Math.max(1, Math.min(20, limit));
            if (ctx != null) {
                ctx.addLink("查看我的优惠券", "/account/coupons");
            }
            String normalized = status == null ? null : status.trim().toUpperCase();
            List<Map<String, Object>> list = couponService.myCoupons(ctx.userId()).stream()
                    .filter(coupon -> normalized == null || normalized.isBlank() || normalized.equals(coupon.status()))
                    .limit(size)
                    .map(this::userCouponMap)
                    .toList();
            return mapOf("coupons", list);
        });
    }

    @Tool(name = "list_my_orders", description = "查询当前用户订单列表，可按订单状态筛选。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listMyOrders(
            @ToolParam(name = "status", description = "订单状态，可选：PENDING_PAYMENT/PAID/SHIPPED/COMPLETED/CANCELLED", required = false) String status,
            @ToolParam(name = "limit", description = "返回数量 1-10，默认 5", required = false) Integer limit,
            AiTurnContext ctx) {
        return support.read(ctx, "list_my_orders", () -> {
            int size = limit == null ? 5 : Math.max(1, Math.min(10, limit));
            var page = orderQueryService.pageForUser(ctx.userId(), 1, size, status);
            List<Map<String, Object>> records = new ArrayList<>();
            for (OrderView order : page.records()) {
                if (ctx != null) {
                    ctx.addLink("查看订单 " + order.orderNo(), "/orders/" + order.id());
                }
                records.add(orderSummary(order));
            }
            return mapOf("total", page.total(), "orders", records);
        });
    }

    @Tool(name = "get_order_detail", description = "查询当前用户某一笔订单的详情（商品、金额、各店铺发货物流、售后状态摘要）。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String getOrderDetail(@ToolParam(name = "orderId", description = "订单ID") Long orderId,
                                 AiTurnContext ctx) {
        return support.read(ctx, "get_order_detail", () -> {
            if (orderId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供订单ID");
            }
            OrderView order = orderQueryService.getOwnedView(ctx.userId(), orderId);
            if (ctx != null) {
                ctx.addLink("查看订单 " + order.orderNo(), "/orders/" + order.id());
            }
            List<Map<String, Object>> items = order.items().stream().map(item -> mapOf(
                    "productId", item.productId(),
                    "productName", item.productName(),
                    "skuName", item.skuName(),
                    "unitPrice", item.unitPrice(),
                    "quantity", item.quantity(),
                    "subtotal", item.subtotal(),
                    "refundedQuantity", item.refundedQuantity(),
                    "returnableQuantity", item.returnableQuantity())).toList();
            List<Map<String, Object>> subOrders = order.subOrders().stream().map(sub -> mapOf(
                    "subOrderId", sub.id(),
                    "subOrderNo", sub.subOrderNo(),
                    "shopName", sub.shopName(),
                    "status", sub.status(),
                    "totalAmount", sub.totalAmount(),
                    "refundedAmount", sub.refundedAmount(),
                    "shippedAt", sub.shippedAt(),
                    "logisticsCompany", sub.logisticsCompany(),
                    "logisticsNo", sub.logisticsNo(),
                    "completedAt", sub.completedAt())).toList();
            return mapOf(
                    "orderId", order.id(),
                    "orderNo", order.orderNo(),
                    "status", order.status(),
                    "originalAmount", order.originalAmount(),
                    "discountAmount", order.discountAmount(),
                    "totalAmount", order.totalAmount(),
                    "refundedAmount", order.refundedAmount(),
                    "couponName", order.couponName(),
                    "receiverName", order.receiverName(),
                    "receiverPhone", AiToolSupport.maskPhone(order.receiverPhone()),
                    "receiverAddress", AiToolSupport.maskAddress(order.receiverAddress()),
                    "createdAt", order.createdAt(),
                    "paidAt", order.paidAt(),
                    "shippedAt", order.shippedAt(),
                    "completedAt", order.completedAt(),
                    "cancelledAt", order.cancelledAt(),
                    "cancelReason", order.cancelReason(),
                    "items", items,
                    "subOrders", subOrders);
        });
    }

    @Tool(name = "list_my_returns", description = "查询当前用户售后记录，可按状态筛选。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listMyReturns(
            @ToolParam(name = "status", description = "售后状态，可选：PENDING_REVIEW/APPROVED/RETURNING/COMPLETED/REJECTED/CANCELLED", required = false) String status,
            @ToolParam(name = "limit", description = "返回数量 1-10，默认 5", required = false) Integer limit,
            AiTurnContext ctx) {
        return support.read(ctx, "list_my_returns", () -> {
            int size = limit == null ? 5 : Math.max(1, Math.min(10, limit));
            if (ctx != null) {
                ctx.addLink("查看退货记录", "/orders?section=returns");
            }
            var page = orderReturnService.pageForUser(ctx.userId(), 1, size, status);
            List<Map<String, Object>> records = page.records().stream().map(item -> mapOf(
                    "returnId", item.id(),
                    "returnNo", item.returnNo(),
                    "orderNo", item.orderNo(),
                    "returnType", item.returnType(),
                    "status", item.status(),
                    "productName", item.productName(),
                    "quantity", item.quantity(),
                    "refundAmount", item.refundAmount(),
                    "reason", item.reason(),
                    "rejectReason", item.rejectReason(),
                    "autoClosed", item.autoClosed(),
                    "createdAt", item.createdAt(),
                    "completedAt", item.completedAt())).toList();
            return mapOf("total", page.total(), "returns", records);
        });
    }

    @Tool(name = "get_return_detail", description = "查询当前用户某条售后申请的详情与处理进度。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String getReturnDetail(@ToolParam(name = "returnId", description = "售后记录ID") Long returnId,
                                  AiTurnContext ctx) {
        return support.read(ctx, "get_return_detail", () -> {
            if (returnId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供售后记录ID");
            }
            OrderReturnView item = orderReturnService.getOwned(ctx.userId(), returnId);
            if (ctx != null) {
                ctx.addLink("查看退货记录", "/orders?section=returns");
            }
            return mapOf(
                    "returnId", item.id(),
                    "returnNo", item.returnNo(),
                    "orderNo", item.orderNo(),
                    "shopName", item.shopName(),
                    "returnType", item.returnType(),
                    "status", item.status(),
                    "productName", item.productName(),
                    "skuName", item.skuName(),
                    "quantity", item.quantity(),
                    "refundAmount", item.refundAmount(),
                    "reason", item.reason(),
                    "description", item.description(),
                    "rejectReason", item.rejectReason(),
                    "returnAddress", item.returnAddress(),
                    "returnLogisticsCompany", item.returnLogisticsCompany(),
                    "returnLogisticsNo", item.returnLogisticsNo(),
                    "autoClosed", item.autoClosed(),
                    "pointsDeducted", item.pointsDeducted(),
                    "receiverPhone", AiToolSupport.maskPhone(item.receiverPhone()),
                    "receiverAddress", AiToolSupport.maskAddress(item.receiverAddress()),
                    "createdAt", item.createdAt(),
                    "reviewedAt", item.reviewedAt(),
                    "rejectedAt", item.rejectedAt(),
                    "returnedAt", item.returnedAt(),
                    "completedAt", item.completedAt(),
                    "cancelledAt", item.cancelledAt());
        });
    }

    @Tool(name = "list_my_favorites", description = "查询当前用户的收藏商品。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listMyFavorites(@ToolParam(name = "limit", description = "返回数量 1-20，默认 10", required = false) Integer limit,
                                  AiTurnContext ctx) {
        return support.read(ctx, "list_my_favorites", () -> {
            int size = limit == null ? 10 : Math.max(1, Math.min(20, limit));
            if (ctx != null) {
                ctx.addLink("查看我的收藏", "/account/favorites");
            }
            var page = favoriteService.page(ctx.userId(), 1, size);
            List<Map<String, Object>> records = new ArrayList<>();
            for (var fav : page.records()) {
                if (ctx != null) {
                    ctx.addLink("查看商品：" + fav.name(), "/products/" + fav.productId());
                }
                records.add(mapOf(
                        "productId", fav.productId(),
                        "name", fav.name(),
                        "price", fav.price(),
                        "onSale", fav.onSale(),
                        "hasStock", fav.stock() > 0));
            }
            return mapOf("total", page.total(), "favorites", records);
        });
    }

    @Tool(name = "list_my_addresses", description = "查询当前用户收货地址列表（手机号和地址脱敏，返回 addressId 用于下单）。只读操作。",
            readOnly = true, concurrencySafe = true)
    public String listMyAddresses(AiTurnContext ctx) {
        return support.read(ctx, "list_my_addresses", () -> {
            if (ctx != null) {
                ctx.addLink("管理收货地址", "/account/addresses");
            }
            List<Map<String, Object>> list = addressService.list(ctx.userId()).stream().map(addr -> mapOf(
                    "addressId", addr.id(),
                    "receiverName", addr.receiverName(),
                    "phoneMasked", AiToolSupport.maskPhone(addr.receiverPhone()),
                    "addressMasked", AiToolSupport.maskAddress(addr.receiverAddress()),
                    "tag", addr.tag(),
                    "isDefault", addr.isDefault())).toList();
            return mapOf("addresses", list);
        });
    }

    // ==================== Write tools (ASK -> confirm -> execute) ====================

    @Tool(name = "add_to_cart", description = "将商品加入当前用户购物车。写操作，必须经过用户确认后才会执行。",
            readOnly = false, concurrencySafe = true)
    public String addToCart(
            @ToolParam(name = "productId", description = "商品ID") Long productId,
            @ToolParam(name = "skuId", description = "规格ID，可选，不传使用首个启用规格", required = false) Long skuId,
            @ToolParam(name = "quantity", description = "数量 1-9999，默认 1", required = false) Integer quantity,
            AiTurnContext turnContext) {
        return support.write(turnContext, "add_to_cart", actionKey -> {
            if (productId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择商品");
            }
            int qty = quantity == null ? 1 : quantity;
            CartView cart = cartService.addItem(turnContext.userId(),
                    new CartItemRequest(productId, skuId, qty));
            turnContext.addLink("查看购物车", "/cart");
            return "已加入购物车，当前购物车共 " + cart.totalQuantity() + " 件商品，合计 ¥"
                    + cart.totalAmount().setScale(2, RoundingMode.HALF_UP) + "。";
        });
    }

    @Tool(name = "update_cart_item", description = "修改购物车中指定规格商品的数量。写操作，必须经过用户确认后才会执行。",
            readOnly = false, concurrencySafe = true)
    public String updateCartItem(
            @ToolParam(name = "skuId", description = "购物车商品规格ID") Long skuId,
            @ToolParam(name = "quantity", description = "新数量 1-9999") Integer quantity,
            AiTurnContext turnContext) {
        return support.write(turnContext, "update_cart_item", actionKey -> {
            if (skuId == null || quantity == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供规格ID与数量");
            }
            CartView cart = cartService.updateItem(turnContext.userId(), skuId, quantity);
            turnContext.addLink("查看购物车", "/cart");
            return "购物车商品数量已更新为 " + quantity + "，当前购物车共 " + cart.totalQuantity() + " 件。";
        });
    }

    @Tool(name = "remove_cart_item", description = "移除购物车中指定规格商品。写操作，必须经过用户确认后才会执行。",
            readOnly = false, concurrencySafe = true)
    public String removeCartItem(
            @ToolParam(name = "skuId", description = "购物车商品规格ID") Long skuId,
            AiTurnContext turnContext) {
        return support.write(turnContext, "remove_cart_item", actionKey -> {
            if (skuId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供规格ID");
            }
            cartService.removeItem(turnContext.userId(), skuId);
            turnContext.addLink("查看购物车", "/cart");
            return "已从购物车移除该商品。";
        });
    }

    @Tool(name = "claim_coupon", description = "领取指定活动优惠券。写操作，必须经过用户确认后才会执行。",
            readOnly = false, concurrencySafe = true)
    public String claimCoupon(
            @ToolParam(name = "couponId", description = "优惠券ID") Long couponId,
            AiTurnContext turnContext) {
        return support.write(turnContext, "claim_coupon", actionKey -> {
            if (couponId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择优惠券");
            }
            UserCouponView coupon = couponService.claim(turnContext.userId(), couponId);
            turnContext.addLink("查看我的优惠券", "/account/coupons");
            return "优惠券「" + coupon.name() + "」领取成功，可在我的优惠券中查看。";
        });
    }

    @Tool(name = "set_favorite", description = "收藏或取消收藏商品。写操作，必须经过用户确认后才会执行。",
            readOnly = false, concurrencySafe = true)
    public String setFavorite(
            @ToolParam(name = "productId", description = "商品ID") Long productId,
            @ToolParam(name = "favorite", description = "true 收藏，false 取消收藏") Boolean favorite,
            AiTurnContext turnContext) {
        return support.write(turnContext, "set_favorite", actionKey -> {
            if (productId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择商品");
            }
            boolean add = favorite == null || favorite;
            if (add) {
                favoriteService.add(turnContext.userId(), productId);
            } else {
                favoriteService.remove(turnContext.userId(), productId);
            }
            turnContext.addLink("查看我的收藏", "/account/favorites");
            return add ? "已收藏该商品。" : "已取消收藏该商品。";
        });
    }

    @Tool(name = "checkin_points", description = "完成当前用户每日积分签到。写操作，必须经过用户确认后才会执行。",
            readOnly = false, concurrencySafe = true)
    public String checkinPoints(AiTurnContext turnContext) {
        return support.write(turnContext, "checkin_points", actionKey -> {
            var result = pointsService.checkIn(turnContext.userId());
            turnContext.addLink("查看我的积分", "/account/points");
            return "签到成功，获得 " + result.points() + " 积分，当前积分余额 " + result.overview().balance() + " 分。";
        });
    }

    @Tool(name = "create_order", description = "为当前用户创建单店铺待支付订单（自动选择最优可用优惠券，不会自动支付）。写操作，必须经过用户确认后才会执行。items 每项包含 productId、skuId(可选)、quantity；addressId 来自 list_my_addresses。",
            readOnly = false, concurrencySafe = true)
    public String createOrder(
            @ToolParam(name = "items", description = "商品列表，每项包含 productId、skuId(可选)、quantity") List<Map<String, Object>> items,
            @ToolParam(name = "addressId", description = "收货地址ID，来自 list_my_addresses") Long addressId,
            AiTurnContext turnContext) {
        return support.write(turnContext, "create_order", idempotencyKey -> {
            if (items == null || items.isEmpty()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择要购买的商品");
            }
            if (addressId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择收货地址");
            }
            AddressView address = addressService.list(turnContext.userId()).stream()
                    .filter(item -> item.id().equals(addressId))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "收货地址不存在，请重新选择"));
            List<OrderItemRequest> orderItems = new ArrayList<>();
            List<CheckoutCouponItemRequest> previewItems = new ArrayList<>();
            for (Map<String, Object> item : items) {
                Long productId = AiInputs.longValue(item, "productId");
                Long skuId = AiInputs.longValue(item, "skuId");
                Integer quantity = AiInputs.intValue(item, "quantity");
                if (productId == null) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "商品信息不完整");
                }
                int qty = quantity == null || quantity < 1 ? 1 : quantity;
                orderItems.add(new OrderItemRequest(productId, skuId, qty));
                previewItems.add(new CheckoutCouponItemRequest(productId, skuId, qty));
            }
            CheckoutCouponPreviewView preview = couponService.previewCheckout(turnContext.userId(),
                    new CheckoutCouponPreviewRequest(previewItems, null, null, null));
            if (preview.shopGroups().size() != 1) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "AI 下单首版仅支持单店铺订单，多店铺商品请前往购物车/结算页选购");
            }
            CheckoutShopCouponGroupView group = preview.shopGroups().get(0);
            CheckoutCouponView best = group.coupons().stream()
                    .filter(CheckoutCouponView::usable)
                    .findFirst()
                    .orElse(null);
            List<ShopCouponSelectionRequest> shopCoupons = best == null ? List.of()
                    : List.of(new ShopCouponSelectionRequest(group.shopId(), List.of(best.userCouponId())));
            CreateOrderRequest request = new CreateOrderRequest(
                    orderItems,
                    address.receiverName(),
                    address.receiverPhone(),
                    address.receiverAddress(),
                    null,
                    null,
                    shopCoupons,
                    null);
            CreateOrderResponse response = orderSubmissionService.submit(
                    turnContext.userId(), request, idempotencyKey);
            turnContext.addLink("查看我的订单", "/orders");
            return "订单已创建，订单号 " + response.orderNo()
                    + "，当前状态为待支付。请前往订单页手动完成支付，AI 不会自动支付。";
        });
    }

    @Tool(name = "cancel_order", description = "取消当前用户的待支付订单（已取消订单重复执行保持幂等）。写操作，必须经过用户确认后才会执行。orderId 来自 list_my_orders / get_order_detail。",
            readOnly = false, concurrencySafe = true)
    public String cancelOrder(
            @ToolParam(name = "orderId", description = "订单ID") Long orderId,
            AiTurnContext turnContext) {
        return support.write(turnContext, "cancel_order", actionKey -> {
            if (orderId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供订单ID");
            }
            OrderView order = orderCancellationService.cancelByUser(turnContext.userId(), orderId);
            turnContext.addLink("查看订单 " + order.orderNo(), "/orders/" + order.id());
            return "订单 " + order.orderNo() + " 已取消，库存与优惠券已按规则释放。";
        });
    }

    @Tool(name = "confirm_receipt", description = "确认当前用户某一笔订单中某个店铺发货单已收货（仅已发货子单可确认）。写操作，必须经过用户确认后才会执行。orderId 与 subOrderId 来自 get_order_detail 的 subOrders[].subOrderId。",
            readOnly = false, concurrencySafe = true)
    public String confirmReceipt(
            @ToolParam(name = "orderId", description = "订单ID") Long orderId,
            @ToolParam(name = "subOrderId", description = "店铺发货单ID") Long subOrderId,
            AiTurnContext turnContext) {
        return support.write(turnContext, "confirm_receipt", actionKey -> {
            if (orderId == null || subOrderId == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请提供订单ID与发货单ID");
            }
            OrderView order = orderService.confirmSubOrder(turnContext.userId(), orderId, subOrderId);
            turnContext.addLink("查看订单 " + order.orderNo(), "/orders/" + order.id());
            return "已确认收货，订单当前状态：" + order.status() + "。";
        });
    }

    // ==================== Mapping helpers ====================

    private Map<String, Object> couponMap(CouponView coupon) {
        return mapOf(
                "couponId", coupon.id(),
                "name", coupon.name(),
                "thresholdAmount", coupon.thresholdAmount(),
                "discountAmount", coupon.discountAmount(),
                "scopeType", coupon.scopeType(),
                "scopeName", coupon.scopeName(),
                "stackable", coupon.stackable(),
                "excludeSeckill", coupon.excludeSeckill(),
                "validStart", coupon.validStart(),
                "validEnd", coupon.validEnd(),
                "claimed", coupon.claimed(),
                "claimState", coupon.claimState());
    }

    private Map<String, Object> userCouponMap(UserCouponView coupon) {
        return mapOf(
                "userCouponId", coupon.id(),
                "couponId", coupon.couponId(),
                "name", coupon.name(),
                "thresholdAmount", coupon.thresholdAmount(),
                "discountAmount", coupon.discountAmount(),
                "status", coupon.status(),
                "scopeName", coupon.scopeName(),
                "stackable", coupon.stackable(),
                "excludeSeckill", coupon.excludeSeckill(),
                "validEnd", coupon.validEnd());
    }

    private Map<String, Object> orderSummary(OrderView order) {
        List<String> itemSummary = order.items().stream()
                .map(item -> item.productName() + (item.skuName() == null || "默认规格".equals(item.skuName())
                        ? "" : "（" + item.skuName() + "）") + " ×" + item.quantity())
                .toList();
        List<Map<String, Object>> subOrders = order.subOrders().stream().map(sub -> mapOf(
                "shopName", sub.shopName(),
                "status", sub.status(),
                "logisticsCompany", sub.logisticsCompany(),
                "logisticsNo", sub.logisticsNo())).toList();
        return mapOf(
                "orderId", order.id(),
                "orderNo", order.orderNo(),
                "status", order.status(),
                "totalAmount", order.totalAmount(),
                "refundedAmount", order.refundedAmount(),
                "createdAt", order.createdAt(),
                "paidAt", order.paidAt(),
                "shippedAt", order.shippedAt(),
                "completedAt", order.completedAt(),
                "items", itemSummary,
                "subOrders", subOrders);
    }

    private static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private static BigDecimal decimal(Double value) {
        return value == null ? null : BigDecimal.valueOf(value);
    }
}
