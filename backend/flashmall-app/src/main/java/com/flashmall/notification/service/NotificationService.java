package com.flashmall.notification.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.notification.entity.Notification;
import com.flashmall.notification.mapper.NotificationMapper;
import com.flashmall.notification.vo.NotificationView;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    public static final String TYPE_ORDER_PAID = "ORDER_PAID";
    public static final String TYPE_ORDER_SHIPPED = "ORDER_SHIPPED";
    public static final String TYPE_ORDER_CANCELLED = "ORDER_CANCELLED";
    public static final String TYPE_ORDER_COMPLETED = "ORDER_COMPLETED";
    public static final String TYPE_REVIEW_RECEIVED = "REVIEW_RECEIVED";
    public static final String TYPE_REVIEW_REPLY = "REVIEW_REPLY";
    public static final String TYPE_CHAT_MESSAGE = "CHAT_MESSAGE";

    private final NotificationMapper notificationMapper;

    public NotificationService(NotificationMapper notificationMapper) {
        this.notificationMapper = notificationMapper;
    }

    public void notifyOrderPaid(Long userId, Long orderId, String orderNo) {
        create(userId, TYPE_ORDER_PAID, "订单支付成功",
                "订单 " + orderNo + " 已支付成功，商家正在备货中。",
                "/orders/" + orderId, orderId);
    }

    public void notifyOrderShipped(Long userId, Long orderId, String orderNo) {
        create(userId, TYPE_ORDER_SHIPPED, "订单已发货",
                "订单 " + orderNo + " 已发货，收到商品后请及时确认收货。",
                "/orders/" + orderId, orderId);
    }

    public void notifyOrderCancelled(Long userId, Long orderId, String orderNo, boolean timeout) {
        String content = timeout
                ? "订单 " + orderNo + " 因超时未支付已自动取消，库存已释放。"
                : "订单 " + orderNo + " 已取消，库存已释放。";
        create(userId, TYPE_ORDER_CANCELLED, "订单已取消", content, "/orders/" + orderId, orderId);
    }

    public void notifyOrderCompleted(Long userId, Long orderId, String orderNo) {
        create(userId, TYPE_ORDER_COMPLETED, "订单已完成",
                "订单 " + orderNo + " 已确认收货，快去评价商品分享体验吧。",
                "/orders/" + orderId, orderId);
    }

    public void notifyReviewReceived(Long sellerUserId, Long productId, String productName, Long reviewId,
                                     int rating, String reviewContent) {
        String title = "收到新的商品评价";
        String content = "「" + productName + "」收到 " + rating + " 星评价："
                + snippet(reviewContent, 120);
        create(sellerUserId, TYPE_REVIEW_RECEIVED, title, content, "/seller/reviews?productId=" + productId,
                reviewId);
    }

    public void notifyReviewReply(Long buyerUserId, Long productId, String productName, Long reviewId,
                                  String replyContent) {
        String title = "商家回复了你的评价";
        String content = "您对「" + productName + "」的评价收到商家回复："
                + snippet(replyContent, 120);
        create(buyerUserId, TYPE_REVIEW_REPLY, title, content, "/products/" + productId, reviewId);
    }

    public void notifyChatMessage(Long recipientUserId, String recipientRole, Long conversationId,
                                  String senderLabel, String messageContent) {
        if (recipientUserId == null) {
            return;
        }
        boolean toBuyer = "USER".equals(recipientRole);
        String title = toBuyer ? "收到新的聊天消息" : "收到新的买家咨询";
        String content = "来自 " + senderLabel + "：" + snippet(messageContent, 120);
        String link = toBuyer
                ? "/messages?conversationId=" + conversationId
                : "/seller/chat?conversationId=" + conversationId;
        LocalDateTime now = LocalDateTime.now();
        Notification existing = notificationMapper.selectOne(Wrappers.<Notification>lambdaQuery()
                .eq(Notification::getUserId, recipientUserId)
                .eq(Notification::getType, TYPE_CHAT_MESSAGE)
                .eq(Notification::getBizId, conversationId)
                .isNull(Notification::getReadAt)
                .orderByDesc(Notification::getId)
                .last("LIMIT 1"));
        if (existing != null) {
            existing.setTitle(title);
            existing.setContent(content);
            existing.setLink(link);
            existing.setUpdatedAt(now);
            notificationMapper.updateById(existing);
            return;
        }
        create(recipientUserId, TYPE_CHAT_MESSAGE, title, content, link, conversationId);
    }

    public void markChatRead(Long userId, Long conversationId) {
        if (userId == null || conversationId == null) {
            return;
        }
        notificationMapper.markChatRead(userId, conversationId, LocalDateTime.now());
    }

    @Transactional
    public NotificationView markRead(Long userId, Long notificationId) {
        Notification notification = notificationMapper.selectById(notificationId);
        if (notification == null || !notification.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "通知不存在");
        }
        if (notification.getReadAt() == null) {
            LocalDateTime now = LocalDateTime.now();
            notificationMapper.update(null, Wrappers.<Notification>lambdaUpdate()
                    .eq(Notification::getId, notificationId)
                    .eq(Notification::getUserId, userId)
                    .isNull(Notification::getReadAt)
                    .set(Notification::getReadAt, now)
                    .set(Notification::getUpdatedAt, now));
            notification = notificationMapper.selectById(notificationId);
        }
        return NotificationView.from(notification);
    }

    @Transactional
    public long markAllRead(Long userId) {
        return notificationMapper.markAllRead(userId, LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public PageResult<NotificationView> page(Long userId, long page, long size, Boolean unreadOnly) {
        Page<Notification> result = notificationMapper.selectPage(new Page<>(page, size),
                Wrappers.<Notification>lambdaQuery()
                        .eq(Notification::getUserId, userId)
                        .isNull(Boolean.TRUE.equals(unreadOnly), Notification::getReadAt)
                        .orderByDesc(Notification::getCreatedAt)
                        .orderByDesc(Notification::getId));
        List<NotificationView> views = result.getRecords().stream().map(NotificationView::from).toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long userId) {
        return notificationMapper.countUnread(userId);
    }

    private void create(Long userId, String type, String title, String content, String link, Long bizId) {
        if (userId == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setType(type);
        notification.setTitle(snippet(title, 100));
        notification.setContent(snippet(content, 500));
        notification.setLink(link == null ? "" : snippet(link, 255));
        notification.setBizId(bizId);
        notification.setCreatedAt(now);
        notification.setUpdatedAt(now);
        notificationMapper.insert(notification);
    }

    private static String snippet(String value, int maxLength) {
        String text = value == null ? "" : value.trim();
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength - 1) + "…";
    }
}
