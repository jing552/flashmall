package com.flashmall.ai.action;

import com.flashmall.ai.model.AiActionCard;
import com.flashmall.ai.model.AiActionField;
import com.flashmall.ai.tool.AiInputs;
import com.flashmall.cart.service.CartService;
import com.flashmall.cart.vo.CartItemView;
import com.flashmall.cart.vo.CartView;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.coupon.dto.CheckoutCouponItemRequest;
import com.flashmall.coupon.dto.CheckoutCouponPreviewRequest;
import com.flashmall.coupon.dto.ShopCouponSelectionRequest;
import com.flashmall.coupon.service.CouponService;
import com.flashmall.coupon.vo.CheckoutCouponPreviewView;
import com.flashmall.coupon.vo.CheckoutCouponView;
import com.flashmall.coupon.vo.CheckoutShopCouponGroupView;
import com.flashmall.coupon.vo.CouponView;
import com.flashmall.order.service.OrderQueryService;
import com.flashmall.order.vo.OrderSubOrderView;
import com.flashmall.order.vo.OrderView;
import com.flashmall.points.service.PointsService;
import com.flashmall.product.service.ProductService;
import com.flashmall.product.vo.ProductSkuView;
import com.flashmall.product.vo.ProductView;
import com.flashmall.user.service.AddressService;
import com.flashmall.user.vo.AddressView;
import io.agentscope.core.message.ToolUseBlock;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class AiActionPreviewService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ProductService productService;
    private final CartService cartService;
    private final CouponService couponService;
    private final AddressService addressService;
    private final PointsService pointsService;
    private final OrderQueryService orderQueryService;

    public AiActionPreviewService(ProductService productService, CartService cartService,
                                  CouponService couponService, AddressService addressService,
                                  PointsService pointsService, OrderQueryService orderQueryService) {
        this.productService = productService;
        this.cartService = cartService;
        this.couponService = couponService;
        this.addressService = addressService;
        this.pointsService = pointsService;
        this.orderQueryService = orderQueryService;
    }

    public AiActionCard buildCard(Long userId, List<ToolUseBlock> toolCalls) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return new AiActionCard("UNKNOWN", "确认操作", "请确认是否执行该操作",
                    List.of(), null);
        }
        if (toolCalls.size() == 1) {
            ToolUseBlock call = toolCalls.get(0);
            return buildSingleCard(userId, call.getName(), call.getInput());
        }
        List<AiActionField> fields = new ArrayList<>();
        String type = toolCalls.get(0).getName();
        for (int i = 0; i < toolCalls.size(); i++) {
            ToolUseBlock call = toolCalls.get(i);
            AiActionCard sub = buildSingleCard(userId, call.getName(), call.getInput());
            fields.add(new AiActionField("操作 " + (i + 1), sub.title()));
            fields.addAll(sub.fields());
        }
        return new AiActionCard(type, "确认以下操作", "本次将执行 " + toolCalls.size() + " 项写操作，请确认",
                fields, null);
    }

    private AiActionCard buildSingleCard(Long userId, String toolName, Map<String, Object> input) {
        try {
            return switch (toolName) {
                case "add_to_cart" -> previewAddToCart(userId, input);
                case "update_cart_item" -> previewUpdateCart(userId, input);
                case "remove_cart_item" -> previewRemoveCart(userId, input);
                case "claim_coupon" -> previewClaimCoupon(userId, input);
                case "set_favorite" -> previewSetFavorite(userId, input);
                case "checkin_points" -> previewCheckin(userId);
                case "create_order" -> previewCreateOrder(userId, input);
                case "cancel_order" -> previewCancelOrder(userId, input);
                case "confirm_receipt" -> previewConfirmReceipt(userId, input);
                default -> new AiActionCard(toolName, "确认操作",
                        "请确认是否执行 " + toolName, List.of(), null);
            };
        } catch (BusinessException ex) {
            return new AiActionCard(toolName, "操作确认（预览校验未通过）", ex.getMessage(),
                    List.of(new AiActionField("提示", ex.getMessage())), ex.getMessage());
        } catch (RuntimeException ex) {
            return new AiActionCard(toolName, "操作确认", "操作信息暂无法完整预览，确认时将再次校验",
                    List.of(), "操作信息暂无法完整预览，确认时将再次校验");
        }
    }

    private AiActionCard previewAddToCart(Long userId, Map<String, Object> input) {
        Long productId = AiInputs.longValue(input, "productId");
        Long skuId = AiInputs.longValue(input, "skuId");
        int quantity = defaultQuantity(AiInputs.intValue(input, "quantity"));
        if (productId == null) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST, "请选择商品");
        }
        ProductView product = productService.publicGet(productId);
        ProductSkuView sku = resolveSku(product, skuId);
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("商品", product.name()));
        fields.add(new AiActionField("规格", sku == null ? "默认规格" : sku.specSummary()));
        fields.add(new AiActionField("数量", String.valueOf(quantity)));
        if (sku != null) {
            fields.add(new AiActionField("单价", "¥" + sku.price().setScale(2, RoundingMode.HALF_UP)));
            fields.add(new AiActionField("小计",
                    "¥" + sku.price().multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP)));
        }
        fields.add(new AiActionField("店铺", product.shopName()));
        return new AiActionCard("ADD_TO_CART", "确认加入购物车",
                "将「" + product.name() + "」× " + quantity + " 加入购物车", fields, null);
    }

    private AiActionCard previewUpdateCart(Long userId, Map<String, Object> input) {
        Long skuId = AiInputs.longValue(input, "skuId");
        int quantity = defaultQuantity(AiInputs.intValue(input, "quantity"));
        CartItemView item = findCartItem(userId, skuId);
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("商品", item == null ? "购物车商品" : item.name()));
        fields.add(new AiActionField("规格", item == null ? "skuId=" + skuId : item.skuName()));
        if (item != null) {
            fields.add(new AiActionField("当前数量", String.valueOf(item.quantity())));
        }
        fields.add(new AiActionField("修改后数量", String.valueOf(quantity)));
        return new AiActionCard("UPDATE_CART_ITEM", "确认修改购物车数量",
                "将购物车商品数量修改为 " + quantity, fields, null);
    }

    private AiActionCard previewRemoveCart(Long userId, Map<String, Object> input) {
        Long skuId = AiInputs.longValue(input, "skuId");
        CartItemView item = findCartItem(userId, skuId);
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("商品", item == null ? "购物车商品" : item.name()));
        fields.add(new AiActionField("规格", item == null ? "skuId=" + skuId : item.skuName()));
        if (item != null) {
            fields.add(new AiActionField("数量", String.valueOf(item.quantity())));
        }
        return new AiActionCard("REMOVE_CART_ITEM", "确认移除购物车商品",
                "将从购物车移除该商品", fields, null);
    }

    private AiActionCard previewClaimCoupon(Long userId, Map<String, Object> input) {
        Long couponId = AiInputs.longValue(input, "couponId");
        CouponView coupon = couponService.listCampaign(userId).stream()
                .filter(item -> item.id().equals(couponId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        com.flashmall.common.exception.ErrorCode.NOT_FOUND, "优惠券不存在或已下架"));
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("优惠券", coupon.name()));
        fields.add(new AiActionField("门槛", "满 ¥" + coupon.thresholdAmount().stripTrailingZeros().toPlainString()
                + " 可用"));
        fields.add(new AiActionField("优惠", "减 ¥" + coupon.discountAmount().stripTrailingZeros().toPlainString()));
        fields.add(new AiActionField("适用范围", coupon.scopeName() == null || coupon.scopeName().isBlank()
                ? "全场" : coupon.scopeName()));
        fields.add(new AiActionField("有效期", formatRange(coupon.validStart(), coupon.validEnd())));
        return new AiActionCard("CLAIM_COUPON", "确认领取优惠券",
                "领取「" + coupon.name() + "」", fields, null);
    }

    private AiActionCard previewSetFavorite(Long userId, Map<String, Object> input) {
        Long productId = AiInputs.longValue(input, "productId");
        Boolean favorite = AiInputs.boolValue(input, "favorite");
        if (productId == null) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST, "请选择商品");
        }
        ProductView product = productService.publicGet(productId);
        boolean add = favorite == null || favorite;
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("商品", product.name()));
        fields.add(new AiActionField("操作", add ? "收藏商品" : "取消收藏"));
        return new AiActionCard("SET_FAVORITE", add ? "确认收藏商品" : "确认取消收藏",
                (add ? "收藏「" : "取消收藏「") + product.name() + "」", fields, null);
    }

    private AiActionCard previewCheckin(Long userId) {
        var overview = pointsService.overview(userId);
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("当前积分", String.valueOf(overview.balance())));
        fields.add(new AiActionField("今日签到",
                overview.checkin() != null && overview.checkin().checkedToday() ? "已签到" : "未签到"));
        if (overview.checkin() != null) {
            fields.add(new AiActionField("今日可得", overview.checkin().todayPoints() + " 积分"));
        }
        return new AiActionCard("CHECKIN_POINTS", "确认每日签到", "完成今日积分签到", fields, null);
    }

    private AiActionCard previewCreateOrder(Long userId, Map<String, Object> input) {
        Long addressId = AiInputs.longValue(input, "addressId");
        List<Map<String, Object>> rawItems = AiInputs.mapList(input, "items");
        if (addressId == null) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST, "请选择收货地址");
        }
        if (rawItems.isEmpty()) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST, "请选择要购买的商品");
        }
        AddressView address = addressService.list(userId).stream()
                .filter(item -> item.id().equals(addressId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        com.flashmall.common.exception.ErrorCode.NOT_FOUND, "收货地址不存在，请重新选择"));
        List<CheckoutCouponItemRequest> items = new ArrayList<>();
        List<String> itemDescriptions = new ArrayList<>();
        for (Map<String, Object> item : rawItems) {
            Long productId = AiInputs.longValue(item, "productId");
            Long skuId = AiInputs.longValue(item, "skuId");
            int quantity = defaultQuantity(AiInputs.intValue(item, "quantity"));
            if (productId == null) {
                throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST, "商品信息不完整");
            }
            items.add(new CheckoutCouponItemRequest(productId, skuId, quantity));
            ProductView product = productService.publicGet(productId);
            ProductSkuView sku = resolveSku(product, skuId);
            itemDescriptions.add(product.name() + "（" + (sku == null ? "默认规格" : sku.specSummary())
                    + "）× " + quantity);
        }
        CheckoutCouponPreviewView preview = couponService.previewCheckout(userId,
                new CheckoutCouponPreviewRequest(items, null, null, null));
        if (preview.shopGroups().size() != 1) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST,
                    "AI 下单首版仅支持单店铺订单，多店铺商品请前往购物车/结算页选券下单");
        }
        CheckoutShopCouponGroupView group = preview.shopGroups().get(0);
        CheckoutCouponView best = group.coupons().stream()
                .filter(CheckoutCouponView::usable)
                .findFirst()
                .orElse(null);
        List<ShopCouponSelectionRequest> shopCoupons = List.of();
        if (best != null) {
            shopCoupons = List.of(new ShopCouponSelectionRequest(group.shopId(),
                    List.of(best.userCouponId())));
            preview = couponService.previewCheckout(userId,
                    new CheckoutCouponPreviewRequest(items, null, null, shopCoupons));
            group = preview.shopGroups().get(0);
        }
        int perYuan = pointsService.overview(userId).orderPointsPerYuan();
        int estimatedPoints = preview.payableAmount()
                .multiply(BigDecimal.valueOf(perYuan))
                .setScale(0, RoundingMode.FLOOR)
                .intValue();
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("店铺", group.shopName()));
        fields.add(new AiActionField("商品", String.join("；", itemDescriptions)));
        String couponText = preview.appliedCoupons().isEmpty() ? "未使用优惠券"
                : preview.appliedCoupons().stream()
                        .map(c -> c.couponName() + " -¥" + c.discountAmount().setScale(2, RoundingMode.HALF_UP))
                        .reduce((a, b) -> a + "；" + b).orElse("");
        fields.add(new AiActionField("优惠券", couponText));
        fields.add(new AiActionField("商品金额", "¥" + preview.originalAmount().setScale(2, RoundingMode.HALF_UP)));
        fields.add(new AiActionField("优惠金额", "¥" + preview.discountAmount().setScale(2, RoundingMode.HALF_UP)));
        fields.add(new AiActionField("实付金额", "¥" + preview.payableAmount().setScale(2, RoundingMode.HALF_UP)));
        fields.add(new AiActionField("预计获得积分", estimatedPoints + " 积分"));
        fields.add(new AiActionField("收货人", address.receiverName() + " " + address.receiverPhone()));
        fields.add(new AiActionField("收货地址", address.receiverAddress()));
        fields.add(new AiActionField("提示", "确认后将生成待支付订单，支付需你在订单页手动完成"));
        return new AiActionCard("CREATE_ORDER", "确认提交订单",
                "将生成待支付订单，实付 ¥" + preview.payableAmount().setScale(2, RoundingMode.HALF_UP),
                fields, null);
    }

    private AiActionCard previewCancelOrder(Long userId, Map<String, Object> input) {
        Long orderId = AiInputs.longValue(input, "orderId");
        if (orderId == null) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST, "请提供订单ID");
        }
        OrderView order = orderQueryService.getOwnedView(userId, orderId);
        if (!"PENDING_PAYMENT".equals(order.status()) && !"CANCELLED".equals(order.status())) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.CONFLICT, "仅待支付订单可取消");
        }
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("订单号", order.orderNo()));
        fields.add(new AiActionField("订单状态", order.status()));
        fields.add(new AiActionField("订单金额", "¥" + order.totalAmount().setScale(2, RoundingMode.HALF_UP)));
        fields.add(new AiActionField("提示", "取消后将按规则释放库存与优惠券"));
        return new AiActionCard("CANCEL_ORDER", "确认取消订单",
                "将取消订单 " + order.orderNo(), fields, null);
    }

    private AiActionCard previewConfirmReceipt(Long userId, Map<String, Object> input) {
        Long orderId = AiInputs.longValue(input, "orderId");
        Long subOrderId = AiInputs.longValue(input, "subOrderId");
        if (orderId == null || subOrderId == null) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.BAD_REQUEST,
                    "请提供订单ID与发货单ID");
        }
        OrderView order = orderQueryService.getOwnedView(userId, orderId);
        OrderSubOrderView subOrder = order.subOrders().stream()
                .filter(item -> subOrderId.equals(item.id()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        com.flashmall.common.exception.ErrorCode.NOT_FOUND, "发货单不存在"));
        if (!"SHIPPED".equals(subOrder.status()) && !"COMPLETED".equals(subOrder.status())) {
            throw new BusinessException(com.flashmall.common.exception.ErrorCode.CONFLICT, "仅已发货商品可确认收货");
        }
        List<AiActionField> fields = new ArrayList<>();
        fields.add(new AiActionField("订单号", order.orderNo()));
        fields.add(new AiActionField("店铺", subOrder.shopName()));
        fields.add(new AiActionField("发货单号", subOrder.subOrderNo()));
        fields.add(new AiActionField("当前状态", subOrder.status()));
        fields.add(new AiActionField("物流", subOrder.logisticsCompany() + " " + subOrder.logisticsNo()));
        return new AiActionCard("CONFIRM_RECEIPT", "确认收货",
                "将确认店铺「" + subOrder.shopName() + "」的商品已收货", fields, null);
    }

    private CartItemView findCartItem(Long userId, Long skuId) {
        if (skuId == null) {
            return null;
        }
        CartView cart = cartService.getCart(userId);
        return cart.items().stream()
                .filter(item -> skuId.equals(item.skuId()))
                .findFirst()
                .orElse(null);
    }

    private static ProductSkuView resolveSku(ProductView product, Long skuId) {
        if (product.skus() == null || product.skus().isEmpty()) {
            return null;
        }
        if (skuId != null) {
            return product.skus().stream()
                    .filter(sku -> sku.enabled() && sku.id().equals(skuId))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            com.flashmall.common.exception.ErrorCode.BAD_REQUEST, "所选商品规格不存在或已下架"));
        }
        return product.skus().stream().filter(ProductSkuView::enabled).findFirst().orElse(null);
    }

    private static int defaultQuantity(Integer value) {
        return value == null || value < 1 ? 1 : value;
    }

    private static String formatRange(java.time.LocalDateTime start, java.time.LocalDateTime end) {
        return (start == null ? "" : TIME_FORMAT.format(start)) + " ~ "
                + (end == null ? "" : TIME_FORMAT.format(end));
    }
}
