package com.flashmall.ai.knowledge;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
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

    public record KnowledgeDoc(long id, String docType, String title, String content, int version) {
    }

    public record KnowledgeChunkRow(long docId, String docType, String title, String sourceUrl,
                                    Long productId, String content, String embedding) {
    }

    public record KnowledgeChunkInsert(int chunkIndex, String content, String embedding,
                                       String embeddingProvider, String embeddingModel, int tokenCount) {
    }
}
