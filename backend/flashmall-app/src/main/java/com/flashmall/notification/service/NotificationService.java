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
    public static final String TYPE_SELLER_ORDER_PAID = "SELLER_ORDER_PAID";
    public static final String TYPE_ORDER_SHIPPED = "ORDER_SHIPPED";
    public static final String TYPE_ORDER_CANCELLED = "ORDER_CANCELLED";
    public static final String TYPE_ORDER_COMPLETED = "ORDER_COMPLETED";
    public static final String TYPE_REVIEW_RECEIVED = "REVIEW_RECEIVED";
    public static final String TYPE_REVIEW_REPLY = "REVIEW_REPLY";
    public static final String TYPE_CHAT_MESSAGE = "CHAT_MESSAGE";
    public static final String TYPE_SELLER_APPLICATION = "SELLER_APPLICATION";
    public static final String TYPE_RETURN_APPLIED = "RETURN_APPLIED";
    public static final String TYPE_RETURN_APPROVED = "RETURN_APPROVED";
    public static final String TYPE_RETURN_REJECTED = "RETURN_REJECTED";
    public static final String TYPE_RETURN_SHIPPED = "RETURN_SHIPPED";
    public static final String TYPE_RETURN_COMPLETED = "RETURN_COMPLETED";
    public static final String TYPE_RETURN_AUTO_CLOSED = "RETURN_AUTO_CLOSED";
    public static final String TYPE_LOW_STOCK = "LOW_STOCK";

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

    public void notifySellerOrderPaid(Long sellerUserId, String shopName, String orderNo, Long subOrderId) {
        create(sellerUserId, TYPE_SELLER_ORDER_PAID, "收到新订单",
                "店铺「" + shopName + "」收到新订单 " + orderNo + "，请及时处理发货。",
                "/seller/orders", subOrderId);
    }

    public void notifySubOrderShipped(Long userId, Long orderId, String orderNo, String shopName,
                                      String subOrderNo, Long subOrderId) {
        notifySubOrderShipped(userId, orderId, orderNo, shopName, subOrderNo, subOrderId, "", "");
    }

    public void notifySubOrderShipped(Long userId, Long orderId, String orderNo, String shopName,
                                      String subOrderNo, Long subOrderId,
                                      String logisticsCompany, String logisticsNo) {
        String logistics = "";
        if (logisticsCompany != null && !logisticsCompany.isBlank()
                || logisticsNo != null && !logisticsNo.isBlank()) {
            logistics = "，物流：" + (logisticsCompany == null ? "" : logisticsCompany.trim()) + " "
                    + (logisticsNo == null ? "" : logisticsNo.trim());
        }
        create(userId, TYPE_ORDER_SHIPPED, "包裹已发货",
                "订单 " + orderNo + " 中「" + shopName + "」的商品已发货（发货单 " + subOrderNo
                        + "）" + logistics + "，收到商品后请及时确认收货。",
                "/orders/" + orderId, subOrderId);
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

    public void notifyReturnApplied(Long sellerUserId, String shopName, String returnNo, String orderNo,
                                    String returnType, Long returnId) {
        boolean refundOnly = "REFUND_ONLY".equals(returnType);
        String label = refundOnly ? "仅退款申请" : "退货申请";
        create(sellerUserId, TYPE_RETURN_APPLIED, "收到新的" + label,
                "店铺「" + shopName + "」收到" + label + " " + returnNo + "（订单 " + orderNo + "），请及时审核。",
                "/seller/returns", returnId);
    }

    public void notifyReturnApproved(Long buyerUserId, Long orderId, String returnNo, Long returnId) {
        create(buyerUserId, TYPE_RETURN_APPROVED, "退货申请已通过",
                "退货申请 " + returnNo + " 已通过审核，请将商品寄回并在退货记录中填写退货物流单号。",
                "/orders?section=returns", returnId);
    }

    public void notifyReturnRejected(Long buyerUserId, Long orderId, String returnNo, String reason,
                                     Long returnId) {
        create(buyerUserId, TYPE_RETURN_REJECTED, "退货申请未通过",
                "退货申请 " + returnNo + " 未通过审核：" + snippet(reason, 120) + "。",
                "/orders?section=returns", returnId);
    }

    public void notifyReturnShipped(Long sellerUserId, String returnNo, String logisticsCompany,
                                    String logisticsNo, Long returnId) {
        create(sellerUserId, TYPE_RETURN_SHIPPED, "买家已寄回退货商品",
                "退货申请 " + returnNo + " 已寄回：" + logisticsCompany + " " + logisticsNo
                        + "，请收货后确认退款。",
                "/seller/returns", returnId);
    }

    public void notifyReturnCompleted(Long buyerUserId, Long orderId, String returnNo,
                                      java.math.BigDecimal refundAmount, Long returnId) {
        notifyReturnCompleted(buyerUserId, returnNo, refundAmount, returnId, false);
    }

    public void notifyReturnCompleted(Long buyerUserId, String returnNo,
                                      java.math.BigDecimal refundAmount, Long returnId,
                                      boolean refundOnly) {
        String label = refundOnly ? "仅退款" : "退货退款";
        create(buyerUserId, TYPE_RETURN_COMPLETED, label + "已完成",
                (refundOnly ? "仅退款申请 " : "退货申请 ") + returnNo + " 已完成，退款金额 ¥"
                        + refundAmount.toPlainString() + " 已原路退回（模拟退款）。",
                "/orders?section=returns", returnId);
    }

    public void notifyReturnAutoClosed(Long buyerUserId, String returnNo, boolean refundOnly, Long returnId) {
        String label = refundOnly ? "仅退款申请" : "退货申请";
        create(buyerUserId, TYPE_RETURN_AUTO_CLOSED, label + "已自动关闭",
                label + " " + returnNo + " 因卖家超时未审核已自动关闭，如仍需售后请重新申请。",
                "/orders?section=returns", returnId);
    }

    public void notifyLowStock(Long sellerUserId, String shopName, String productName,
                               String specSummary, int stock, int threshold, Long skuId) {
        String spec = specSummary == null || specSummary.isBlank() || "默认规格".equals(specSummary)
                ? "" : "（" + snippet(specSummary, 80) + "）";
        String content = "店铺「" + shopName + "」商品「" + snippet(productName, 80) + "」" + spec
                + "库存仅剩 " + stock + " 件（预警阈值 " + threshold + " 件），请及时补货。";
        create(sellerUserId, TYPE_LOW_STOCK, "商品库存不足提醒", content, "/seller/products", skuId);
    }

    public void notifySellerApplicationApproved(Long userId, String shopName, Long applicationId) {
        create(userId, TYPE_SELLER_APPLICATION, "开店申请已通过",
                "恭喜！店铺「" + shopName + "」已开通，现在可以进入卖家后台管理商品、评价与买家消息。",
                "/seller/products", applicationId);
    }

    public void notifySellerApplicationRejected(Long userId, String shopName, String remark, Long applicationId) {
        String reason = remark == null || remark.isBlank() ? "资料需要进一步完善" : remark.trim();
        create(userId, TYPE_SELLER_APPLICATION, "开店申请未通过",
                "店铺「" + shopName + "」的开店申请未通过：" + snippet(reason, 120) + "。你可以修改资料后重新提交申请。",
                "/account/seller-application", applicationId);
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
