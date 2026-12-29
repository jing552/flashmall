package com.flashmall.ai.knowledge;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AiKnowledgeStore {

    private final JdbcTemplate jdbcTemplate;

    public AiKnowledgeStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private static final RowMapper<KnowledgeDoc> DOC_MAPPER = (rs, rowNum) -> new KnowledgeDoc(
            rs.getLong("id"),
            rs.getString("doc_type"),
            rs.getString("title"),
            rs.getString("content"),
            rs.getInt("version"));

    private static final RowMapper<KnowledgeChunkRow> CHUNK_MAPPER = (rs, rowNum) -> new KnowledgeChunkRow(
            rs.getLong("doc_id"),
            rs.getString("doc_type"),
            rs.getString("title"),
            rs.getString("source_url"),
            rs.getObject("product_id", Long.class),
            rs.getString("content"),
            rs.getString("embedding"));

    public List<KnowledgeDoc> findPendingDocs(String provider, String model) {
        return jdbcTemplate.query("SELECT d.id, d.doc_type, d.title, d.content, d.version "
                        + "FROM ai_knowledge_docs d WHERE d.status = 'ENABLED' AND ("
                        + "d.indexed_version < d.version "
                        + "OR NOT EXISTS (SELECT 1 FROM ai_knowledge_chunks c WHERE c.doc_id = d.id "
                        + "AND c.embedding_provider = ? AND c.embedding_model = ?) "
                        + "OR EXISTS (SELECT 1 FROM ai_knowledge_chunks c WHERE c.doc_id = d.id "
                        + "AND (c.embedding_provider <> ? OR c.embedding_model <> ?))) ORDER BY d.id",
                DOC_MAPPER, provider, model, provider, model);
    }

    public Optional<Long> findShopRuleDocId(long shopId) {
        List<Long> rows = jdbcTemplate.queryForList(
                "SELECT rule_doc_id FROM ai_shop_rule_selections WHERE shop_id = ?", Long.class, shopId);
        return rows.stream().findFirst();
    }

    public void upsertShopRuleSelection(long shopId, long ruleDocId) {
        jdbcTemplate.update("INSERT INTO ai_shop_rule_selections (shop_id, rule_doc_id) VALUES (?, ?) "
                + "ON DUPLICATE KEY UPDATE rule_doc_id = VALUES(rule_doc_id)", shopId, ruleDocId);
    }

    public void deleteShopRuleSelection(long shopId) {
        jdbcTemplate.update("DELETE FROM ai_shop_rule_selections WHERE shop_id = ?", shopId);
    }

    public List<KnowledgeDoc> findAllEnabledDocs() {
        return jdbcTemplate.query("SELECT id, doc_type, title, content, version FROM ai_knowledge_docs "
                + "WHERE status = 'ENABLED' ORDER BY id", DOC_MAPPER);
    }

    public List<RuleTemplateRow> findRuleTemplates() {
        return jdbcTemplate.query("SELECT id, title, content FROM ai_knowledge_docs "
                        + "WHERE doc_type = 'AFTER_SALES_RULE' AND is_template = 1 AND status = 'ENABLED' "
                        + "ORDER BY id",
                (rs, rowNum) -> new RuleTemplateRow(
                        rs.getLong("id"), rs.getString("title"), rs.getString("content")));
    }

    private static final RowMapper<KnowledgeDocAdminRow> ADMIN_DOC_MAPPER = (rs, rowNum) ->
            new KnowledgeDocAdminRow(
                    rs.getLong("id"),
                    rs.getString("doc_type"),
                    rs.getString("owner_type"),
                    rs.getObject("shop_id", Long.class),
                    rs.getObject("product_id", Long.class),
                    rs.getString("title"),
                    rs.getString("content"),
                    rs.getString("source_url"),
                    rs.getBoolean("is_template"),
                    rs.getString("status"),
                    rs.getInt("version"),
                    rs.getInt("indexed_version"),
                    rs.getInt("chunk_count"),
                    toLocalDateTime(rs.getTimestamp("created_at")),
                    toLocalDateTime(rs.getTimestamp("updated_at")));

    public Optional<KnowledgeDocAdminRow> findDocById(long id) {
        List<KnowledgeDocAdminRow> rows = jdbcTemplate.query(
                "SELECT d.*, (SELECT COUNT(*) FROM ai_knowledge_chunks c WHERE c.doc_id = d.id) AS chunk_count "
                        + "FROM ai_knowledge_docs d WHERE d.id = ?", ADMIN_DOC_MAPPER, id);
        return rows.stream().findFirst();
    }

    public List<KnowledgeDocAdminRow> listDocs(String docType, String status, String keyword,
                                               int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String where = buildDocFilter(docType, status, keyword, args);
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query("SELECT d.*, (SELECT COUNT(*) FROM ai_knowledge_chunks c "
                        + "WHERE c.doc_id = d.id) AS chunk_count FROM ai_knowledge_docs d"
                        + where + " ORDER BY d.id DESC LIMIT ? OFFSET ?",
                ADMIN_DOC_MAPPER, args.toArray());
    }

    public long countDocs(String docType, String status, String keyword) {
        List<Object> args = new ArrayList<>();
        String where = buildDocFilter(docType, status, keyword, args);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_knowledge_docs d" + where, Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    private static String buildDocFilter(String docType, String status, String keyword, List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (docType != null && !docType.isBlank()) {
            where.append(" AND d.doc_type = ?");
            args.add(docType);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND d.status = ?");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (d.title LIKE ? OR d.content LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
        }
        return where.toString();
    }

    @Transactional
    public long insertDoc(KnowledgeDocSave save) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO ai_knowledge_docs (doc_type, owner_type, shop_id, product_id, title, content, "
                            + "source_url, is_template, status, version, indexed_version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 0)",
                    Statement.RETURN_GENERATED_KEYS);
            setDocSaveArgs(ps, save);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to obtain inserted knowledge doc id");
        }
        return key.longValue();
    }

    @Transactional
    public int updateDoc(long id, KnowledgeDocSave save) {
        return jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "UPDATE ai_knowledge_docs SET doc_type = ?, owner_type = ?, shop_id = ?, product_id = ?, "
                            + "title = ?, content = ?, source_url = ?, is_template = ?, status = ?, "
                            + "version = version + 1 WHERE id = ?");
            setDocSaveArgs(ps, save);
            ps.setLong(10, id);
            return ps;
        });
    }

    private static void setDocSaveArgs(PreparedStatement ps, KnowledgeDocSave save) throws SQLException {
        ps.setString(1, save.docType());
        ps.setString(2, save.ownerType());
        if (save.shopId() == null) {
            ps.setNull(3, java.sql.Types.BIGINT);
        } else {
            ps.setLong(3, save.shopId());
        }
        if (save.productId() == null) {
            ps.setNull(4, java.sql.Types.BIGINT);
        } else {
            ps.setLong(4, save.productId());
        }
        ps.setString(5, save.title());
        ps.setString(6, save.content());
        ps.setString(7, save.sourceUrl());
        ps.setBoolean(8, save.template());
        ps.setString(9, save.status());
    }

    @Transactional
    public int updateDocStatus(long id, String status) {
        return jdbcTemplate.update("UPDATE ai_knowledge_docs SET status = ? WHERE id = ?", status, id);
    }

    @Transactional
    public int deleteDoc(long id) {
        return jdbcTemplate.update("DELETE FROM ai_knowledge_docs WHERE id = ?", id);
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    public List<KnowledgeChunkRow> findSearchableChunks(String docType, Long productId, Long shopId,
                                                         Long selectedRuleDocId) {
        StringBuilder sql = new StringBuilder(
                "SELECT d.id AS doc_id, d.doc_type, d.title, d.source_url, d.product_id, c.content, c.embedding "
                        + "FROM ai_knowledge_chunks c JOIN ai_knowledge_docs d ON d.id = c.doc_id "
                        + "WHERE d.status = 'ENABLED'");
        List<Object> args = new ArrayList<>();
        if (docType != null) {
            sql.append(" AND d.doc_type = ?");
            args.add(docType);
        }
        if (productId != null) {
            sql.append(" AND d.product_id = ?");
            args.add(productId);
        }
        if (shopId != null) {
            sql.append(" AND (d.shop_id IS NULL OR d.shop_id = ?)");
            args.add(shopId);
        }
        if ("AFTER_SALES_RULE".equals(docType)) {
            sql.append(" AND d.is_template = 1");
            if (selectedRuleDocId != null) {
                sql.append(" AND d.id = ?");
                args.add(selectedRuleDocId);
            }
        } else if (selectedRuleDocId != null) {
            sql.append(" AND d.id = ?");
            args.add(selectedRuleDocId);
        }
        sql.append(" AND (d.doc_type <> 'PRODUCT_DESCRIPTION' OR EXISTS ("
                + "SELECT 1 FROM products p WHERE p.id = d.product_id AND p.status = 'ON_SALE'))");
        return jdbcTemplate.query(sql.toString(), CHUNK_MAPPER, args.toArray());
    }

    @Transactional
    public void replaceChunksAndMarkIndexed(long docId, int version, List<KnowledgeChunkInsert> chunks) {
        jdbcTemplate.update("DELETE FROM ai_knowledge_chunks WHERE doc_id = ?", docId);
        if (!chunks.isEmpty()) {
            jdbcTemplate.batchUpdate("INSERT INTO ai_knowledge_chunks "
                            + "(doc_id, chunk_index, content, embedding, embedding_provider, embedding_model, token_count) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    new BatchPreparedStatementSetter() {
                        @Override
                        public void setValues(PreparedStatement ps, int i) throws SQLException {
                            KnowledgeChunkInsert chunk = chunks.get(i);
                            ps.setLong(1, docId);
                            ps.setInt(2, chunk.chunkIndex());
                            ps.setString(3, chunk.content());
                            ps.setString(4, chunk.embedding());
                            ps.setString(5, chunk.embeddingProvider());
                            ps.setString(6, chunk.embeddingModel());
                            ps.setInt(7, chunk.tokenCount());
                        }

                        @Override
                        public int getBatchSize() {
                            return chunks.size();
                        }
                    });
        }
        jdbcTemplate.update("UPDATE ai_knowledge_docs SET indexed_version = ? WHERE id = ?", version, docId);
    }

    public void insertRetrievalLog(String queryText, String rewrittenQuery, String docType, Long productId,
                                   Long shopId, int hitCount, Double topScore, int latencyMs,
                                   String embeddingProvider, String embeddingModel, String hitsJson) {
        jdbcTemplate.update("INSERT INTO ai_knowledge_retrieval_logs "
                        + "(query_text, rewritten_query, doc_type, product_id, shop_id, hit_count, top_score, "
                        + "latency_ms, embedding_provider, embedding_model, hits_json) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                queryText, rewrittenQuery, docType, productId, shopId, hitCount, topScore, latencyMs,
                embeddingProvider, embeddingModel, hitsJson);
    }

    public List<RetrievalLogRow> listRetrievalLogs(int limit) {
        return jdbcTemplate.query("SELECT id, query_text, rewritten_query, doc_type, product_id, shop_id, "
                        + "hit_count, top_score, latency_ms, embedding_provider, embedding_model, hits_json, created_at "
                        + "FROM ai_knowledge_retrieval_logs ORDER BY id DESC LIMIT ?",
                (rs, rowNum) -> new RetrievalLogRow(
                        rs.getLong("id"),
                        rs.getString("query_text"),
                        rs.getString("rewritten_query"),
                        rs.getString("doc_type"),
                        rs.getObject("product_id", Long.class),
                        rs.getObject("shop_id", Long.class),
                        rs.getInt("hit_count"),
                        rs.getObject("top_score", Double.class),
                        rs.getInt("latency_ms"),
                        rs.getString("embedding_provider"),
                        rs.getString("embedding_model"),
                        rs.getString("hits_json"),
                        rs.getTimestamp("created_at").toLocalDateTime()),
                Math.max(1, Math.min(limit, 200)));
    }

    public record KnowledgeDoc(long id, String docType, String title, String content, int version) {
    }

    public record RetrievalLogRow(long id, String queryText, String rewrittenQuery, String docType,
                                  Long productId, Long shopId, int hitCount, Double topScore, int latencyMs,
                                  String embeddingProvider, String embeddingModel, String hitsJson,
                                  java.time.LocalDateTime createdAt) {
    }

    public record KnowledgeChunkRow(long docId, String docType, String title, String sourceUrl,
                                    Long productId, String content, String embedding) {
    }

    public record KnowledgeChunkInsert(int chunkIndex, String content, String embedding,
                                       String embeddingProvider, String embeddingModel, int tokenCount) {
    }

    public record KnowledgeDocAdminRow(long id, String docType, String ownerType, Long shopId, Long productId,
                                       String title, String content, String sourceUrl, boolean template,
                                       String status, int version, int indexedVersion, int chunkCount,
                                       LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    public record KnowledgeDocSave(String docType, String ownerType, Long shopId, Long productId, String title,
                                   String content, String sourceUrl, boolean template, String status) {
    }

    public record RuleTemplateRow(long id, String title, String content) {
    }
}
