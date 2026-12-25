package com.flashmall.chat.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.flashmall.chat.dto.SendMessageRequest;
import com.flashmall.chat.entity.ChatConversation;
import com.flashmall.chat.entity.ChatMessage;
import com.flashmall.chat.mapper.ChatConversationMapper;
import com.flashmall.chat.mapper.ChatMessageMapper;
import com.flashmall.chat.vo.ChatConversationView;
import com.flashmall.chat.vo.ChatEventView;
import com.flashmall.chat.vo.ChatMessageView;
import com.flashmall.common.api.PageResult;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import com.flashmall.notification.service.NotificationService;
import com.flashmall.product.entity.Product;
import com.flashmall.product.enums.ProductStatus;
import com.flashmall.product.mapper.ProductMapper;
import com.flashmall.shop.entity.Shop;
import com.flashmall.shop.mapper.ShopMapper;
import com.flashmall.user.entity.User;
import com.flashmall.user.mapper.UserMapper;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ChatService {

    public static final String ROLE_BUYER = "USER";
    public static final String ROLE_SELLER = "SELLER";
    private static final String EVENT_MESSAGE = "MESSAGE";
    private static final String EVENT_READ = "READ";
    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatConversationMapper conversationMapper;
    private final ChatMessageMapper messageMapper;
    private final ProductMapper productMapper;
    private final ShopMapper shopMapper;
    private final UserMapper userMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final NotificationService notificationService;
    private final SimpUserRegistry simpUserRegistry;

    public ChatService(ChatConversationMapper conversationMapper, ChatMessageMapper messageMapper,
                       ProductMapper productMapper, ShopMapper shopMapper, UserMapper userMapper,
                       SimpMessagingTemplate messagingTemplate, NotificationService notificationService,
                       SimpUserRegistry simpUserRegistry) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.productMapper = productMapper;
        this.shopMapper = shopMapper;
        this.userMapper = userMapper;
        this.messagingTemplate = messagingTemplate;
        this.notificationService = notificationService;
        this.simpUserRegistry = simpUserRegistry;
    }

    @Transactional
    public ChatConversationView startBuyerConversation(Long buyerId, Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null || !ProductStatus.ON_SALE.name().equals(product.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "商品不存在或已下架");
        }
        Shop shop = shopMapper.selectById(product.getShopId());
        if (shop == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "店铺不存在");
        }
        if (buyerId != null && buyerId.equals(shop.getSellerUserId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能和自己店铺发起会话，请选择其他店铺的商品咨询");
        }
        ChatConversation conversation = conversationMapper.selectOne(Wrappers.<ChatConversation>lambdaQuery()
                .eq(ChatConversation::getBuyerId, buyerId)
                .eq(ChatConversation::getShopId, shop.getId())
                .eq(ChatConversation::getProductId, productId));
        if (conversation == null) {
            LocalDateTime now = LocalDateTime.now();
            ChatConversation created = new ChatConversation();
            created.setBuyerId(buyerId);
            created.setShopId(shop.getId());
            created.setProductId(productId);
            created.setLastMessage("");
            created.setLastMessageAt(now);
            created.setBuyerUnread(0);
            created.setSellerUnread(0);
            created.setCreatedAt(now);
            created.setUpdatedAt(now);
            try {
                conversationMapper.insert(created);
                conversation = created;
            } catch (DuplicateKeyException ex) {
                conversation = conversationMapper.selectOne(Wrappers.<ChatConversation>lambdaQuery()
                        .eq(ChatConversation::getBuyerId, buyerId)
                        .eq(ChatConversation::getShopId, shop.getId())
                        .eq(ChatConversation::getProductId, productId));
            }
        }
        if (conversation == null) {
            throw new BusinessException(ErrorCode.CONFLICT, "会话创建失败，请重试");
        }
        return toView(conversation, true);
    }

    @Transactional(readOnly = true)
    public PageResult<ChatConversationView> buyerPage(Long buyerId, long page, long size) {
        Page<ChatConversation> result = conversationMapper.selectPage(new Page<>(page, size),
                Wrappers.<ChatConversation>lambdaQuery()
                        .eq(ChatConversation::getBuyerId, buyerId)
                        .orderByDesc(ChatConversation::getLastMessageAt)
                        .orderByDesc(ChatConversation::getId));
        List<ChatConversationView> views = result.getRecords().stream()
                .map(conversation -> toView(conversation, true))
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional(readOnly = true)
    public PageResult<ChatConversationView> sellerPage(Long shopId, long page, long size) {
        Page<ChatConversation> result = conversationMapper.selectPage(new Page<>(page, size),
                Wrappers.<ChatConversation>lambdaQuery()
                        .eq(ChatConversation::getShopId, shopId)
                        .orderByDesc(ChatConversation::getLastMessageAt)
                        .orderByDesc(ChatConversation::getId));
        List<ChatConversationView> views = result.getRecords().stream()
                .map(conversation -> toView(conversation, false))
                .toList();
        return new PageResult<>(views, result.getTotal(), page, size);
    }

    @Transactional(readOnly = true)
    public List<ChatMessageView> buyerMessages(Long buyerId, Long conversationId, Long afterId, int limit) {
        return messages(requireBuyerConversation(buyerId, conversationId), afterId, limit);
    }

    @Transactional(readOnly = true)
    public List<ChatMessageView> sellerMessages(Long shopId, Long conversationId, Long afterId, int limit) {
        return messages(requireSellerConversation(shopId, conversationId), afterId, limit);
    }

    private List<ChatMessageView> messages(ChatConversation conversation, Long afterId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        List<ChatMessage> records;
        if (afterId != null && afterId > 0) {
            records = messageMapper.selectList(Wrappers.<ChatMessage>lambdaQuery()
                    .eq(ChatMessage::getConversationId, conversation.getId())
                    .gt(ChatMessage::getId, afterId)
                    .orderByAsc(ChatMessage::getId)
                    .last("LIMIT " + safeLimit));
        } else {
            records = messageMapper.selectList(Wrappers.<ChatMessage>lambdaQuery()
                    .eq(ChatMessage::getConversationId, conversation.getId())
                    .orderByDesc(ChatMessage::getId)
                    .last("LIMIT " + safeLimit));
            Collections.reverse(records);
        }
        return records.stream().map(ChatMessageView::from).toList();
    }

    @Transactional
    public ChatMessageView sendBuyerMessage(Long buyerId, Long conversationId, SendMessageRequest request) {
        ChatConversation conversation = requireBuyerConversation(buyerId, conversationId);
        return sendMessage(conversation, buyerId, ROLE_BUYER, request.content());
    }

    @Transactional
    public ChatMessageView sendSellerMessage(Long shopId, Long conversationId, SendMessageRequest request) {
        ChatConversation conversation = requireSellerConversation(shopId, conversationId);
        Shop shop = shopMapper.selectById(shopId);
        return sendMessage(conversation, shop.getSellerUserId(), ROLE_SELLER, request.content());
    }

    private ChatMessageView sendMessage(ChatConversation conversation, Long senderId, String senderRole,
                                        String rawContent) {
        String content = rawContent.trim();
        LocalDateTime now = LocalDateTime.now();
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversation.getId());
        message.setSenderId(senderId);
        message.setSenderRole(senderRole);
        message.setContent(content);
        message.setCreatedAt(now);
        messageMapper.insert(message);

        if (ROLE_BUYER.equals(senderRole)) {
            conversationMapper.touchOnBuyerMessage(conversation.getId(), content, now);
        } else {
            conversationMapper.touchOnSellerMessage(conversation.getId(), content, now);
        }
        ChatConversation updated = conversationMapper.selectById(conversation.getId());
        pushMessage(updated, message);
        notifyOfflineRecipient(updated, senderRole, content);
        return ChatMessageView.from(message);
    }

    @Transactional
    public ChatConversationView markBuyerRead(Long buyerId, Long conversationId) {
        ChatConversation conversation = requireBuyerConversation(buyerId, conversationId);
        LocalDateTime now = LocalDateTime.now();
        conversationMapper.markBuyerRead(conversation.getId(), now);
        messageMapper.markReadByOtherSide(conversation.getId(), ROLE_BUYER, now);
        notificationService.markChatRead(buyerId, conversation.getId());
        ChatConversation updated = conversationMapper.selectById(conversation.getId());
        ChatConversationView view = toView(updated, true);
        afterCommit(() -> pushSafely(updated.getBuyerId(), new ChatEventView(EVENT_READ, view, null)));
        return view;
    }

    @Transactional
    public ChatConversationView markSellerRead(Long shopId, Long conversationId) {
        ChatConversation conversation = requireSellerConversation(shopId, conversationId);
        LocalDateTime now = LocalDateTime.now();
        conversationMapper.markSellerRead(conversation.getId(), now);
        messageMapper.markReadByOtherSide(conversation.getId(), ROLE_SELLER, now);
        ChatConversation updated = conversationMapper.selectById(conversation.getId());
        ChatConversationView view = toView(updated, false);
        Shop shop = shopMapper.selectById(shopId);
        if (shop != null) {
            notificationService.markChatRead(shop.getSellerUserId(), conversation.getId());
            afterCommit(() -> pushSafely(shop.getSellerUserId(), new ChatEventView(EVENT_READ, view, null)));
        }
        return view;
    }

    @Transactional(readOnly = true)
    public long buyerUnreadCount(Long buyerId) {
        return conversationMapper.sumBuyerUnread(buyerId);
    }

    @Transactional(readOnly = true)
    public long sellerUnreadCount(Long shopId) {
        return conversationMapper.sumSellerUnread(shopId);
    }

    private void pushMessage(ChatConversation conversation, ChatMessage message) {
        ChatConversationView buyerView = toView(conversation, true);
        ChatConversationView sellerView = toView(conversation, false);
        ChatMessageView messageView = ChatMessageView.from(message);
        Shop shop = shopMapper.selectById(conversation.getShopId());
        Long sellerUserId = shop == null ? null : shop.getSellerUserId();
        afterCommit(() -> {
            pushSafely(conversation.getBuyerId(), new ChatEventView(EVENT_MESSAGE, buyerView, messageView));
            if (sellerUserId != null) {
                pushSafely(sellerUserId, new ChatEventView(EVENT_MESSAGE, sellerView, messageView));
            }
        });
    }

    private void notifyOfflineRecipient(ChatConversation conversation, String senderRole, String content) {
        Shop shop = shopMapper.selectById(conversation.getShopId());
        if (shop == null) {
            return;
        }
        if (ROLE_BUYER.equals(senderRole)) {
            Long sellerUserId = shop.getSellerUserId();
            if (sellerUserId == null || isOnline(sellerUserId)) {
                return;
            }
            User buyer = userMapper.selectById(conversation.getBuyerId());
            String buyerLabel = buyer == null
                    ? "买家"
                    : (buyer.getNickname() == null || buyer.getNickname().isBlank()
                            ? buyer.getUsername()
                            : buyer.getNickname());
            notificationService.notifyChatMessage(sellerUserId, ROLE_SELLER, conversation.getId(),
                    buyerLabel, content);
        } else {
            Long buyerId = conversation.getBuyerId();
            if (buyerId == null || isOnline(buyerId)) {
                return;
            }
            notificationService.notifyChatMessage(buyerId, ROLE_BUYER, conversation.getId(),
                    shop.getName(), content);
        }
    }

    private boolean isOnline(Long userId) {
        try {
            return simpUserRegistry.getUser(String.valueOf(userId)) != null;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private void pushSafely(Long userId, ChatEventView event) {
        if (userId == null) {
            return;
        }
        try {
            messagingTemplate.convertAndSendToUser(String.valueOf(userId), "/queue/chat", event);
        } catch (RuntimeException ex) {
            log.warn("Failed to push chat event to user {}: {}", userId, ex.getMessage());
        }
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private ChatConversation requireBuyerConversation(Long buyerId, Long conversationId) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !conversation.getBuyerId().equals(buyerId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return conversation;
    }

    private ChatConversation requireSellerConversation(Long shopId, Long conversationId) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !conversation.getShopId().equals(shopId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return conversation;
    }

    private ChatConversationView toView(ChatConversation conversation, boolean buyerView) {
        Product product = productMapper.selectById(conversation.getProductId());
        Shop shop = shopMapper.selectById(conversation.getShopId());
        User buyer = userMapper.selectById(conversation.getBuyerId());
        return new ChatConversationView(
                conversation.getId(),
                conversation.getBuyerId(),
                buyer == null ? "" : buyer.getUsername(),
                buyer == null ? "" : buyer.getNickname(),
                conversation.getShopId(),
                shop == null ? "" : shop.getName(),
                conversation.getProductId(),
                product == null ? "" : product.getName(),
                product == null ? "" : product.getImageUrl(),
                conversation.getLastMessage() == null ? "" : conversation.getLastMessage(),
                conversation.getLastMessageAt(),
                buyerView
                        ? (conversation.getBuyerUnread() == null ? 0 : conversation.getBuyerUnread())
                        : (conversation.getSellerUnread() == null ? 0 : conversation.getSellerUnread()),
                conversation.getCreatedAt());
    }
}
