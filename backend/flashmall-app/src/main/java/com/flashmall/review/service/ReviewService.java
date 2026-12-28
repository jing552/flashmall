package com.flashmall.review.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.order.entity.Order;
import com.flashmall.order.entity.OrderItem;
import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.enums.OrderStatus;
import com.flashmall.order.mapper.OrderItemMapper;
import com.flashmall.order.mapper.OrderMapper;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import com.flashmall.product.entity.Product;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.product.service.ProductService;
import com.flashmall.review.dto.CreateReviewRequest;
import com.flashmall.review.dto.ReplyReviewRequest;
import com.flashmall.review.entity.Review;
import com.flashmall.review.mapper.ReviewMapper;
import com.flashmall.review.vo.ProductReviewsView;
import com.flashmall.review.vo.PublicReviewView;
import com.flashmall.review.vo.ReviewView;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewService {

    private final ReviewMapper reviewMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderSubOrderMapper orderSubOrderMapper;
    private final UserMapper userMapper;
    private final ProductMapper productMapper;
    private final ProductService productService;
    private final ShopMapper shopMapper;
    private final NotificationService notificationService;

    public ReviewService(ReviewMapper reviewMapper, OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                         OrderSubOrderMapper orderSubOrderMapper,
                         UserMapper userMapper, ProductMapper productMapper, ProductService productService,
                         ShopMapper shopMapper, NotificationService notificationService) {
        this.reviewMapper = reviewMapper;
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderSubOrderMapper = orderSubOrderMapper;
        this.userMapper = userMapper;
        this.productMapper = productMapper;
        this.productService = productService;
        this.shopMapper = shopMapper;
        this.notificationService = notificationService;
    }

    @Transactional
    public ReviewView create(Long userId, Long orderId, Long itemId, CreateReviewRequest request) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        OrderItem item = orderItemMapper.selectById(itemId);
        boolean orderCompleted = OrderStatus.COMPLETED.name().equals(order.getStatus());
        if (!orderCompleted) {
            OrderSubOrder subOrder = item == null || item.getSubOrderId() == null
                    ? null
                    : orderSubOrderMapper.selectById(item.getSubOrderId());
            boolean subOrderCompleted = item != null && item.getOrderId().equals(orderId)
                    && subOrder != null && OrderStatus.COMPLETED.name().equals(subOrder.getStatus());
            if (!subOrderCompleted) {
                throw new BusinessException(ErrorCode.CONFLICT, "仅已完成订单可评价");
            }
        }
        if (item == null || !item.getOrderId().equals(orderId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "订单商品不存在");
        }
        long existing = reviewMapper.selectCount(Wrappers.<Review>lambdaQuery()
                .eq(Review::getOrderItemId, itemId));
        if (existing > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "该商品已评价");
        }

        LocalDateTime now = LocalDateTime.now();
        Review review = new Review();
        review.setOrderId(orderId);
        review.setOrderItemId(itemId);
        review.setProductId(item.getProductId());
        review.setUserId(userId);
        review.setRating(request.rating());
        review.setContent(request.content().trim());
        review.setCreatedAt(now);
        review.setUpdatedAt(now);
        try {
            reviewMapper.insert(review);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "该商品已评价");
        }
        Product product = productMapper.selectById(item.getProductId());
        if (product != null && product.getShopId() != null) {
            Shop shop = shopMapper.selectById(product.getShopId());
            if (shop != null && !shop.getSellerUserId().equals(userId)) {
                notificationService.notifyReviewReceived(shop.getSellerUserId(), product.getId(),
                        item.getProductName(), review.getId(), request.rating(), review.getContent());
            }
        }
        return toView(review, item.getProductName(), userMapper.selectById(userId));
    }

    @Transactional(readOnly = true)
    public ProductReviewsView publicReviews(Long productId, long page, long size) {
        productService.publicGet(productId);
        Page<Review> result = reviewMapper.selectPage(new Page<>(page, size), Wrappers.<Review>lambdaQuery()
                .eq(Review::getProductId, productId)
                .orderByDesc(Review::getCreatedAt)
                .orderByDesc(Review::getId));
        Map<Long, User> users = usersById(result.getRecords().stream().map(Review::getUserId).toList());
        List<PublicReviewView> views = result.getRecords().stream()
                .map(review -> new PublicReviewView(
                        review.getId(),
                        review.getProductId(),
                        nicknameOf(users.get(review.getUserId())),
                        review.getRating(),
                        review.getContent(),
                        review.getCreatedAt(),
                        review.getReplyContent(),
                        review.getRepliedAt()))
                .toList();
        BigDecimal averageRating = reviewMapper.selectAverageRating(productId);
        if (averageRating == null) {
            averageRating = BigDecimal.ZERO;
        }
        averageRating = averageRating.setScale(2, RoundingMode.HALF_UP);
        return new ProductReviewsView(averageRating, result.getTotal(),
                new PageResult<>(views, result.getTotal(), page, size));
    }

    @Transactional(readOnly = true)
    public PageResult<ReviewView> adminPage(long page, long size, Long productId, Integer rating,
                                            String keyword, Boolean replied) {
        LambdaQueryWrapper<Review> query = reviewQuery(productId, rating, keyword, replied);
        Page<Review> result = reviewMapper.selectPage(new Page<>(page, size), query);
        return toAdminPage(result, page, size);
    }

    @Transactional(readOnly = true)
    public PageResult<ReviewView> sellerPage(Long shopId, long page, long size, Long productId, Integer rating,
                                             String keyword, Boolean replied) {
        List<Long> ownedProductIds = productMapper.selectList(Wrappers.<Product>lambdaQuery()
                        .select(Product::getId)
                        .eq(Product::getShopId, shopId)).stream()
                .map(Product::getId)
                .toList();
        if (ownedProductIds.isEmpty() || (productId != null && !ownedProductIds.contains(productId))) {
            return new PageResult<>(List.of(), 0L, page, size);
        }
        LambdaQueryWrapper<Review> query = reviewQuery(productId, rating, keyword, replied)
                .in(Review::getProductId, productId != null ? List.of(productId) : ownedProductIds);
        Page<Review> result = reviewMapper.selectPage(new Page<>(page, size), query);
        return toAdminPage(result, page, size);
    }

    private LambdaQueryWrapper<Review> reviewQuery(Long productId, Integer rating, String keyword, Boolean replied) {
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        return Wrappers.<Review>lambdaQuery()
                .eq(productId != null, Review::getProductId, productId)
                .eq(rating != null, Review::getRating, rating)
                .isNotNull(Boolean.TRUE.equals(replied), Review::getRepliedAt)
                .isNull(Boolean.FALSE.equals(replied), Review::getRepliedAt)
                .and(!normalizedKeyword.isEmpty(), wrapper -> wrapper
                        .like(Review::getContent, normalizedKeyword)
                        .or()
                        .like(Review::getReplyContent, normalizedKeyword))
                .orderByDesc(Review::getCreatedAt)
                .orderByDesc(Review::getId);
    }

    private PageResult<ReviewView> toAdminPage(Page<Review> result, long page, long size) {
        if (result.getRecords().isEmpty()) {
            return new PageResult<>(List.of(), result.getTotal(), page, size);
        }
        Map<Long, User> users = usersById(result.getRecords().stream().map(Review::getUserId).toList());
        List<Long> productIds = result.getRecords().stream().map(Review::getProductId).distinct().toList();
        Map<Long, Product> products = productMapper.selectByIds(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        List<ReviewView> views = result.getRecords().stream()
                .map(review -> {
                    Product product = products.get(review.getProductId());
                    return toView(review, product == null ? "" : product.getName(), users.get(review.getUserId()));
                })
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional
    public ReviewView reply(Long reviewId, Long adminId, ReplyReviewRequest request) {
        return applyReply(requireReview(reviewId), adminId, request);
    }

    @Transactional
    public ReviewView replyForShop(Long shopId, Long reviewId, Long actorId, ReplyReviewRequest request) {
        return applyReply(requireReviewForShop(shopId, reviewId), actorId, request);
    }

    private ReviewView applyReply(Review review, Long actorId, ReplyReviewRequest request) {
        String previousReply = review.getReplyContent();
        String content = request.content().trim();
        LocalDateTime now = LocalDateTime.now();
        review.setReplyContent(content);
        review.setRepliedAt(now);
        review.setRepliedBy(actorId);
        review.setUpdatedAt(now);
        reviewMapper.updateById(review);
        Product product = productMapper.selectById(review.getProductId());
        String productName = product == null ? "" : product.getName();
        if ((previousReply == null || previousReply.isBlank()) && !review.getUserId().equals(actorId)) {
            notificationService.notifyReviewReply(review.getUserId(), review.getProductId(), productName,
                    review.getId(), content);
        }
        return toView(review, productName, userMapper.selectById(review.getUserId()));
    }

    @Transactional
    public ReviewView deleteReply(Long reviewId) {
        return clearReply(requireReview(reviewId));
    }

    @Transactional
    public ReviewView deleteReplyForShop(Long shopId, Long reviewId) {
        return clearReply(requireReviewForShop(shopId, reviewId));
    }

    private ReviewView clearReply(Review review) {
        reviewMapper.update(null, Wrappers.<Review>lambdaUpdate()
                .eq(Review::getId, review.getId())
                .set(Review::getReplyContent, null)
                .set(Review::getRepliedAt, null)
                .set(Review::getRepliedBy, null)
                .set(Review::getUpdatedAt, LocalDateTime.now()));
        review.setReplyContent(null);
        review.setRepliedAt(null);
        review.setRepliedBy(null);
        return adminView(review);
    }

    private Review requireReview(Long reviewId) {
        Review review = reviewMapper.selectById(reviewId);
        if (review == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "评价不存在");
        }
        return review;
    }

    private Review requireReviewForShop(Long shopId, Long reviewId) {
        Review review = requireReview(reviewId);
        Product product = productMapper.selectById(review.getProductId());
        if (product == null || shopId == null || !shopId.equals(product.getShopId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "评价不存在");
        }
        return review;
    }

    private ReviewView adminView(Review review) {
        Product product = productMapper.selectById(review.getProductId());
        return toView(review, product == null ? "" : product.getName(),
                userMapper.selectById(review.getUserId()));
    }

    private Map<Long, User> usersById(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectByIds(userIds.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private static ReviewView toView(Review review, String productName, User user) {
        return new ReviewView(
                review.getId(),
                review.getOrderId(),
                review.getOrderItemId(),
                review.getProductId(),
                productName,
                review.getUserId(),
                user == null ? "" : user.getUsername(),
                nicknameOf(user),
                review.getRating(),
                review.getContent(),
                review.getCreatedAt(),
                review.getReplyContent(),
                review.getRepliedAt());
    }

    private static String nicknameOf(User user) {
        if (user == null || user.getNickname() == null || user.getNickname().isBlank()) {
            return "匿名用户";
        }
        return user.getNickname();
    }
}
