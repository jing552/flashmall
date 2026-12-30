package com.flashmall.ai.observability;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AiAdminStatsService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final JdbcTemplate jdbcTemplate;

    public AiAdminStatsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public AiStatsView stats(int days) {
        int safeDays = Math.max(1, Math.min(30, days));
        LocalDate today = LocalDate.now(ZONE);
        LocalDateTime todayStart = today.atStartOfDay();
        LocalDateTime tomorrowStart = today.plusDays(1).atStartOfDay();
        Timestamp from = Timestamp.valueOf(todayStart);
        Timestamp to = Timestamp.valueOf(tomorrowStart);

        long conversations = count("SELECT COUNT(*) FROM ai_conversations "
                + "WHERE created_at >= ? AND created_at < ?", from, to);
        long userMessages = count("SELECT COUNT(*) FROM ai_messages "
                + "WHERE role = 'USER' AND created_at >= ? AND created_at < ?", from, to);
        long assistantMessages = count("SELECT COUNT(*) FROM ai_messages "
                + "WHERE role = 'ASSISTANT' AND created_at >= ? AND created_at < ?", from, to);

        ModelTotals model = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) AS calls, "
                        + "COALESCE(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END), 0) AS success, "
                        + "COALESCE(SUM(CASE WHEN status <> 'SUCCESS' THEN 1 ELSE 0 END), 0) AS failed, "
                        + "COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens, "
                        + "COALESCE(SUM(completion_tokens), 0) AS completion_tokens, "
                        + "COALESCE(SUM(total_tokens), 0) AS total_tokens, "
                        + "COALESCE(AVG(CASE WHEN status = 'SUCCESS' THEN latency_ms END), 0) AS avg_latency "
                        + "FROM ai_model_calls WHERE created_at >= ? AND created_at < ?",
                (rs, rowNum) -> new ModelTotals(
                        rs.getLong("calls"), rs.getLong("success"), rs.getLong("failed"),
                        rs.getLong("prompt_tokens"), rs.getLong("completion_tokens"),
                        rs.getLong("total_tokens"), rs.getDouble("avg_latency")),
                from, to);

        ToolTotals tool = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) AS calls, "
                        + "COALESCE(SUM(CASE WHEN status <> 'SUCCESS' THEN 1 ELSE 0 END), 0) AS errors, "
                        + "COALESCE(AVG(duration_ms), 0) AS avg_duration "
                        + "FROM ai_tool_calls WHERE created_at >= ? AND created_at < ?",
                (rs, rowNum) -> new ToolTotals(
                        rs.getLong("calls"), rs.getLong("errors"), rs.getDouble("avg_duration")),
                from, to);

        Map<String, Long> actions = new LinkedHashMap<>();
        jdbcTemplate.query("SELECT status, COUNT(*) AS total FROM ai_pending_actions "
                        + "WHERE updated_at >= ? AND updated_at < ? GROUP BY status",
                rs -> {
                    actions.put(rs.getString("status"), rs.getLong("total"));
                }, from, to);

        RetrievalTotals retrieval = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) AS total, COALESCE(AVG(latency_ms), 0) AS avg_latency "
                        + "FROM ai_knowledge_retrieval_logs WHERE created_at >= ? AND created_at < ?",
                (rs, rowNum) -> new RetrievalTotals(rs.getLong("total"), rs.getDouble("avg_latency")),
                from, to);
        long feedbackUp = count("SELECT COUNT(*) FROM ai_message_feedback "
                + "WHERE rating = 'UP' AND updated_at >= ? AND updated_at < ?", from, to);
        long feedbackDown = count("SELECT COUNT(*) FROM ai_message_feedback "
                + "WHERE rating = 'DOWN' AND updated_at >= ? AND updated_at < ?", from, to);

        TodayStats todayStats = new TodayStats(
                conversations, userMessages, assistantMessages,
                model.calls(), model.success(), model.failed(),
                model.promptTokens(), model.completionTokens(), model.totalTokens(),
                round(model.avgLatencyMs()),
                tool.calls(), tool.errors(), round(tool.avgDurationMs()),
                actions.getOrDefault("PENDING", 0L),
                actions.getOrDefault("EXECUTED", 0L),
                actions.getOrDefault("REJECTED", 0L),
                actions.getOrDefault("EXPIRED", 0L),
                actions.getOrDefault("FAILED", 0L),
                retrieval.total(), round(retrieval.avgLatencyMs()),
                feedbackUp, feedbackDown);

        List<ToolStat> topTools = jdbcTemplate.query(
                "SELECT tool_name, COUNT(*) AS calls, "
                        + "COALESCE(SUM(CASE WHEN status <> 'SUCCESS' THEN 1 ELSE 0 END), 0) AS errors, "
                        + "COALESCE(AVG(duration_ms), 0) AS avg_duration "
                        + "FROM ai_tool_calls WHERE created_at >= ? AND created_at < ? "
                        + "GROUP BY tool_name ORDER BY calls DESC, tool_name ASC LIMIT 8",
                (rs, rowNum) -> new ToolStat(
                        rs.getString("tool_name"), rs.getLong("calls"), rs.getLong("errors"),
                        round(rs.getDouble("avg_duration"))),
                from, to);

        return new AiStatsView(todayStats, dailyTrend(today, safeDays), topTools);
    }

    public List<AdminFeedbackRow> feedback(int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        return jdbcTemplate.query(
                "SELECT f.id, f.message_id, f.conversation_id, f.rating, f.reason, f.comment, "
                        + "m.content AS message_content, f.created_at, f.updated_at "
                        + "FROM ai_message_feedback f LEFT JOIN ai_messages m ON m.id = f.message_id "
                        + "ORDER BY f.updated_at DESC, f.id DESC LIMIT ?",
                (rs, rowNum) -> new AdminFeedbackRow(
                        rs.getLong("id"),
                        rs.getLong("message_id"),
                        rs.getLong("conversation_id"),
                        rs.getString("rating"),
                        rs.getString("reason") == null ? "" : rs.getString("reason"),
                        rs.getString("comment") == null ? "" : rs.getString("comment"),
                        rs.getString("message_content") == null ? "" : rs.getString("message_content"),
                        rs.getTimestamp("created_at") == null ? null
                                : rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getTimestamp("updated_at") == null ? null
                                : rs.getTimestamp("updated_at").toLocalDateTime()),
                safeLimit);
    }

    private List<DailyStats> dailyTrend(LocalDate today, int days) {
        LocalDate firstDay = today.minusDays(days - 1L);
        Timestamp from = Timestamp.valueOf(firstDay.atStartOfDay());
        Timestamp to = Timestamp.valueOf(today.plusDays(1).atStartOfDay());
        Map<String, DailyStats> byDay = new LinkedHashMap<>();
        jdbcTemplate.query(
                "SELECT DATE(created_at) AS day, COUNT(*) AS calls, "
                        + "COALESCE(SUM(total_tokens), 0) AS tokens, "
                        + "COALESCE(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END), 0) AS success, "
                        + "COALESCE(SUM(CASE WHEN status <> 'SUCCESS' THEN 1 ELSE 0 END), 0) AS failed, "
                        + "COALESCE(AVG(latency_ms), 0) AS avg_latency "
                        + "FROM ai_model_calls WHERE created_at >= ? AND created_at < ? "
                        + "GROUP BY DATE(created_at) ORDER BY day",
                rs -> {
                    String date = rs.getDate("day").toLocalDate().toString();
                    byDay.put(date, new DailyStats(date, rs.getLong("calls"), rs.getLong("tokens"),
                            rs.getLong("success"), rs.getLong("failed"),
                            round(rs.getDouble("avg_latency"))));
                }, from, to);
        List<DailyStats> result = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            String date = firstDay.plusDays(i).toString();
            result.add(byDay.getOrDefault(date, new DailyStats(date, 0, 0, 0, 0, 0)));
        }
        return result;
    }

    private long count(String sql, Timestamp from, Timestamp to) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, from, to);
        return value == null ? 0 : value;
    }

    private static double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private record ModelTotals(long calls, long success, long failed, long promptTokens,
                               long completionTokens, long totalTokens, double avgLatencyMs) {
    }

    private record ToolTotals(long calls, long errors, double avgDurationMs) {
    }

    private record RetrievalTotals(long total, double avgLatencyMs) {
    }

    public record AiStatsView(TodayStats today, List<DailyStats> daily, List<ToolStat> topTools) {
    }

    public record TodayStats(long conversations, long userMessages, long assistantMessages,
                             long modelCalls, long modelSuccess, long modelFailed,
                             long promptTokens, long completionTokens, long totalTokens,
                             double avgLatencyMs, long toolCalls, long toolErrors,
                             double avgToolDurationMs, long pendingActions, long executedActions,
                             long rejectedActions, long expiredActions, long failedActions,
                             long retrievalLogs, double avgRetrievalLatencyMs,
                             long feedbackUp, long feedbackDown) {
    }

    public record AdminFeedbackRow(long id, long messageId, long conversationId, String rating,
                                   String reason, String comment, String messageContent,
                                   LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record DailyStats(String date, long calls, long tokens, long success, long failed,
                             double avgLatencyMs) {
    }

    public record ToolStat(String tool, long calls, long errors, double avgDurationMs) {
    }
}
