package com.flashmall.ai.service;

import com.flashmall.ai.model.AiFeedbackView;
import com.flashmall.ai.model.AiMessage;
import com.flashmall.ai.store.AiStore;
import com.flashmall.common.exception.BusinessException;
import com.flashmall.common.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AiFeedbackService {

    private static final Set<String> RATINGS = Set.of("UP", "DOWN");

    private final AiStore store;

    public AiFeedbackService(AiStore store) {
        this.store = store;
    }

    @Transactional
    public AiFeedbackView saveFeedback(Long userId, Long messageId, String rating, String reason, String comment) {
        if (userId == null || messageId == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "反馈消息不正确");
        }
        String normalizedRating = rating == null ? "" : rating.trim().toUpperCase();
        if (!RATINGS.contains(normalizedRating)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择点赞或点踩");
        }
        AiMessage message = store.findUserMessage(messageId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "消息不存在或无权评价"));
        if (!"ASSISTANT".equals(message.role()) || !"TEXT".equals(message.messageType())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "仅支持对 AI 客服回答进行反馈");
        }
        String safeReason = reason == null ? "" : reason.trim();
        String safeComment = comment == null ? "" : comment.trim();
        if (safeReason.length() > 64) {
            safeReason = safeReason.substring(0, 64);
        }
        if (safeComment.length() > 500) {
            safeComment = safeComment.substring(0, 500);
        }
        if ("UP".equals(normalizedRating)) {
            safeReason = "";
            safeComment = "";
        }
        store.upsertFeedback(messageId, message.conversationId(), userId, normalizedRating,
                safeReason, safeComment, LocalDateTime.now());
        return store.findFeedback(messageId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR, "反馈保存失败，请稍后重试"));
    }
}
