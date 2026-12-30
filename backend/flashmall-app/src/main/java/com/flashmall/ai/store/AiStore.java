package com.flashmall.ai.store;

import com.flashmall.ai.model.AiConversation;
import com.flashmall.ai.model.AiFeedbackView;
import com.flashmall.ai.model.AiMessage;
import com.flashmall.ai.model.AiPendingAction;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class AiStore {

    private final JdbcTemplate jdbcTemplate;

    public AiStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private static final RowMapper<AiConversation> CONVERSATION_MAPPER = (rs, rowNum) -> new AiConversation(
            rs.getLong("id"),
            rs.getString("conversation_no"),
            rs.getLong("user_id"),
            rs.getString("title"),
            rs.getString("provider"),
            rs.getString("model"),
            rs.getString("context_summary"),
            rs.getObject("compact_before_message_id", Long.class),
            toLocal(rs.getTimestamp("summary_updated_at")),
            toLocal(rs.getTimestamp("last_message_at")),
            toLocal(rs.getTimestamp("created_at")),
            toLocal(rs.getTimestamp("updated_at")));

    private static final RowMapper<AiMessage> MESSAGE_MAPPER = (rs, rowNum) -> new AiMessage(
            rs.getLong("id"),
            rs.getLong("conversation_id"),
            rs.getLong("user_id"),
            rs.getString("role"),
            rs.getString("message_type"),
            rs.getString("content"),
            rs.getString("metadata"),
            rs.getString("trace_id"),
            toLocal(rs.getTimestamp("created_at")));

    private static final RowMapper<AiPendingAction> ACTION_MAPPER = (rs, rowNum) -> new AiPendingAction(
            rs.getLong("id"),
            rs.getString("action_no"),
            rs.getLong("user_id"),
            rs.getLong("conversation_id"),
            rs.getObject("message_id", Long.class),
            rs.getString("reply_id"),
            rs.getString("tool_calls_json"),
            rs.getString("preview_json"),
            rs.getString("status"),
            rs.getString("idempotency_key"),
            rs.getString("result_json"),
            rs.getString("error_message"),
            toLocal(rs.getTimestamp("expires_at")),
            toLocal(rs.getTimestamp("executed_at")),
            toLocal(rs.getTimestamp("created_at")),
            toLocal(rs.getTimestamp("updated_at")));

    public long insertConversation(String conversationNo, Long userId, String provider, String model,
                                   LocalDateTime now) {
        return insert("INSERT INTO ai_conversations (conversation_no, user_id, title, provider, model, "
                        + "last_message_at, created_at, updated_at) VALUES (?, ?, '新对话', ?, ?, ?, ?, ?)",
                conversationNo, userId, provider, model, now, now, now);
    }

    public Optional<AiConversation> findConversationByNo(String conversationNo, Long userId) {
        return queryOne("SELECT * FROM ai_conversations WHERE conversation_no = ? AND user_id = ?",
                CONVERSATION_MAPPER, conversationNo, userId);
    }

    public Optional<AiConversation> findConversationById(Long id, Long userId) {
        return queryOne("SELECT * FROM ai_conversations WHERE id = ? AND user_id = ?",
                CONVERSATION_MAPPER, id, userId);
    }

    public List<AiConversation> listConversations(Long userId, long offset, long size) {
        return jdbcTemplate.query("SELECT * FROM ai_conversations WHERE user_id = ? "
                        + "ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
                CONVERSATION_MAPPER, userId, size, offset);
    }

    public long countConversations(Long userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_conversations WHERE user_id = ?", Long.class, userId);
        return count == null ? 0 : count;
    }

    public int updateConversationTitle(String conversationNo, Long userId, String title, LocalDateTime now) {
        return jdbcTemplate.update("UPDATE ai_conversations SET title = ?, updated_at = ? "
                        + "WHERE conversation_no = ? AND user_id = ?",
                title, now, conversationNo, userId);
    }

    public void touchConversation(Long conversationId, LocalDateTime now) {
        jdbcTemplate.update("UPDATE ai_conversations SET last_message_at = ?, updated_at = ? WHERE id = ?",
                now, now, conversationId);
    }

    public void updateConversationSummary(Long conversationId, String summary, Long compactBeforeMessageId,
                                          LocalDateTime now) {
        jdbcTemplate.update("UPDATE ai_conversations SET context_summary = ?, compact_before_message_id = ?, "
                        + "summary_updated_at = ?, updated_at = ? WHERE id = ?",
                summary, compactBeforeMessageId, now, now, conversationId);
    }

    public Optional<AiConversation> findConversationByIdInternal(Long id) {
        return queryOne("SELECT * FROM ai_conversations WHERE id = ?", CONVERSATION_MAPPER, id);
    }

    public long insertMessage(Long conversationId, Long userId, String role, String messageType, String content,
                              String metadata, String traceId, LocalDateTime now) {
        long id = insert("INSERT INTO ai_messages (conversation_id, user_id, role, message_type, content, "
                        + "metadata, trace_id, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                conversationId, userId, role, messageType, content, metadata, traceId, now);
        touchConversation(conversationId, now);
        return id;
    }

    public List<AiMessage> listMessages(Long conversationId, Long userId, long limit, long offset) {
        return jdbcTemplate.query("SELECT * FROM ai_messages WHERE conversation_id = ? AND user_id = ? "
                        + "ORDER BY id ASC LIMIT ? OFFSET ?",
                MESSAGE_MAPPER, conversationId, userId, limit, offset);
    }

    public long countMessages(Long conversationId, Long userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_messages WHERE conversation_id = ? AND user_id = ?",
                Long.class, conversationId, userId);
        return count == null ? 0 : count;
    }

    public void updateMessageMetadata(Long messageId, String metadata) {
        jdbcTemplate.update("UPDATE ai_messages SET metadata = ? WHERE id = ?", metadata, messageId);
    }

    public Optional<AiMessage> findUserMessage(Long messageId, Long userId) {
        if (messageId == null || userId == null) {
            return Optional.empty();
        }
        return queryOne("SELECT * FROM ai_messages WHERE id = ? AND user_id = ?", MESSAGE_MAPPER,
                messageId, userId);
    }

    public Optional<AiFeedbackView> findFeedback(Long messageId, Long userId) {
        if (messageId == null || userId == null) {
            return Optional.empty();
        }
        return queryOne("SELECT message_id, rating, reason, comment, updated_at FROM ai_message_feedback "
                        + "WHERE message_id = ? AND user_id = ?",
                (rs, rowNum) -> new AiFeedbackView(
                        rs.getLong("message_id"),
                        rs.getString("rating"),
                        rs.getString("reason") == null ? "" : rs.getString("reason"),
                        rs.getString("comment") == null ? "" : rs.getString("comment"),
                        toLocal(rs.getTimestamp("updated_at"))),
                messageId, userId);
    }

    public List<AiFeedbackView> findFeedbackByMessageIds(Long userId, java.util.Collection<Long> messageIds) {
        if (userId == null || messageIds == null || messageIds.isEmpty()) {
            return List.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(messageIds.size(), "?"));
        List<Object> args = new java.util.ArrayList<>();
        args.add(userId);
        args.addAll(messageIds);
        return jdbcTemplate.query("SELECT message_id, rating, reason, comment, updated_at FROM ai_message_feedback "
                        + "WHERE user_id = ? AND message_id IN (" + placeholders + ")",
                (rs, rowNum) -> new AiFeedbackView(
                        rs.getLong("message_id"),
                        rs.getString("rating"),
                        rs.getString("reason") == null ? "" : rs.getString("reason"),
                        rs.getString("comment") == null ? "" : rs.getString("comment"),
                        toLocal(rs.getTimestamp("updated_at"))),
                args.toArray());
    }

    public void upsertFeedback(Long messageId, Long conversationId, Long userId, String rating,
                               String reason, String comment, LocalDateTime now) {
        jdbcTemplate.update("INSERT INTO ai_message_feedback "
                        + "(message_id, conversation_id, user_id, rating, reason, comment, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE "
                        + "rating = VALUES(rating), reason = VALUES(reason), comment = VALUES(comment), "
                        + "updated_at = VALUES(updated_at)",
                messageId, conversationId, userId, rating, reason, comment, now, now);
    }

    public long insertAction(String actionNo, Long userId, Long conversationId, String replyId,
                             String toolCallsJson, String previewJson, String idempotencyKey,
                             LocalDateTime expiresAt, LocalDateTime now) {
        return insert("INSERT INTO ai_pending_actions (action_no, user_id, conversation_id, message_id, reply_id, "
                        + "tool_calls_json, preview_json, status, idempotency_key, expires_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, NULL, ?, ?, ?, 'PENDING', ?, ?, ?, ?)",
                actionNo, userId, conversationId, replyId, toolCallsJson, previewJson, idempotencyKey,
                expiresAt, now, now);
    }

    public Optional<AiPendingAction> findActionByNo(String actionNo, Long userId) {
        return queryOne("SELECT * FROM ai_pending_actions WHERE action_no = ? AND user_id = ?",
                ACTION_MAPPER, actionNo, userId);
    }

    public Optional<AiPendingAction> findActionById(Long id) {
        return queryOne("SELECT * FROM ai_pending_actions WHERE id = ?", ACTION_MAPPER, id);
    }

    public Optional<AiPendingAction> findActionByNoInternal(String actionNo) {
        return queryOne("SELECT * FROM ai_pending_actions WHERE action_no = ?", ACTION_MAPPER, actionNo);
    }

    public Optional<AiPendingAction> findActionByNoForUpdate(String actionNo) {
        return queryOne("SELECT * FROM ai_pending_actions WHERE action_no = ? FOR UPDATE",
                ACTION_MAPPER, actionNo);
    }

    public Optional<AiPendingAction> findActionByIdForUpdate(Long id) {
        return queryOne("SELECT * FROM ai_pending_actions WHERE id = ? FOR UPDATE", ACTION_MAPPER, id);
    }

    public void bindActionMessage(long actionId, long messageId) {
        jdbcTemplate.update("UPDATE ai_pending_actions SET message_id = ? WHERE id = ?", messageId, actionId);
    }

    public int transitionActionByNo(String actionNo, Long userId, String fromStatus, String toStatus,
                                    LocalDateTime now) {
        return jdbcTemplate.update("UPDATE ai_pending_actions SET status = ?, updated_at = ? "
                        + "WHERE action_no = ? AND user_id = ? AND status = ?",
                toStatus, now, actionNo, userId, fromStatus);
    }

    public int markActionExecuted(long actionId, String resultJson, LocalDateTime now) {
        return jdbcTemplate.update("UPDATE ai_pending_actions SET status = 'EXECUTED', result_json = ?, "
                        + "error_message = '', executed_at = ?, updated_at = ? WHERE id = ? AND status = 'APPROVED'",
                resultJson, now, now, actionId);
    }

    public int markActionFailed(long actionId, String errorMessage, String resultJson, LocalDateTime now) {
        return jdbcTemplate.update("UPDATE ai_pending_actions SET status = 'FAILED', error_message = ?, "
                        + "result_json = ?, updated_at = ? WHERE id = ? AND status = 'APPROVED'",
                errorMessage, resultJson, now, actionId);
    }

    public int updateActionResult(long actionId, String resultJson, LocalDateTime now) {
        return jdbcTemplate.update("UPDATE ai_pending_actions SET result_json = ?, updated_at = ? "
                        + "WHERE id = ? AND status = 'APPROVED'",
                resultJson, now, actionId);
    }

    public int markActionStatus(long actionId, String status, LocalDateTime now) {
        return jdbcTemplate.update("UPDATE ai_pending_actions SET status = ?, updated_at = ? WHERE id = ?",
                status, now, actionId);
    }

    public List<AiPendingAction> findExpiredPending(LocalDateTime now, int limit) {
        return jdbcTemplate.query("SELECT * FROM ai_pending_actions WHERE status = 'PENDING' "
                        + "AND expires_at <= ? ORDER BY expires_at ASC LIMIT ?",
                ACTION_MAPPER, now, limit);
    }

    public int expireIfPending(String actionNo, LocalDateTime now) {
        return jdbcTemplate.update("UPDATE ai_pending_actions SET status = 'EXPIRED', updated_at = ? "
                        + "WHERE action_no = ? AND status = 'PENDING' AND expires_at <= ?",
                now, actionNo, now);
    }

    public void insertToolCall(Long conversationId, Long messageId, Long userId, String toolCallId,
                               String toolName, String toolType, String actionNo, String status,
                               int durationMs, String traceId) {
        jdbcTemplate.update("INSERT INTO ai_tool_calls (conversation_id, message_id, user_id, tool_call_id, "
                        + "tool_name, tool_type, action_no, status, duration_ms, trace_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                conversationId, messageId, userId, safe(toolCallId), toolName, toolType, safe(actionNo),
                status, durationMs, safe(traceId));
    }

    public void insertModelCall(Long conversationId, Long messageId, Long userId, String callType,
                                String provider, String model, Integer promptTokens, Integer completionTokens,
                                Integer totalTokens, int latencyMs, String status, String errorCategory,
                                String traceId) {
        jdbcTemplate.update("INSERT INTO ai_model_calls (conversation_id, message_id, user_id, call_type, "
                        + "provider, model, prompt_tokens, completion_tokens, total_tokens, latency_ms, "
                        + "status, error_category, trace_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                conversationId, messageId, userId, callType, safe(provider), safe(model), promptTokens,
                completionTokens, totalTokens, latencyMs, status, safe(errorCategory), safe(traceId));
    }

    public void deleteConversationData(Long conversationId, Long userId) {
        jdbcTemplate.update("DELETE FROM ai_pending_actions WHERE conversation_id = ? AND user_id = ?",
                conversationId, userId);
        jdbcTemplate.update("DELETE FROM ai_tool_calls WHERE conversation_id = ? AND user_id = ?",
                conversationId, userId);
        jdbcTemplate.update("DELETE FROM ai_model_calls WHERE conversation_id = ? AND user_id = ?",
                conversationId, userId);
        jdbcTemplate.update("DELETE FROM ai_messages WHERE conversation_id = ? AND user_id = ?",
                conversationId, userId);
        jdbcTemplate.update("DELETE FROM ai_conversations WHERE id = ? AND user_id = ?",
                conversationId, userId);
    }

    private long insert(String sql, Object... args) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to obtain generated key");
        }
        return key.longValue();
    }

    private <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... args) {
        List<T> list = jdbcTemplate.query(sql, mapper, args);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    private static LocalDateTime toLocal(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
