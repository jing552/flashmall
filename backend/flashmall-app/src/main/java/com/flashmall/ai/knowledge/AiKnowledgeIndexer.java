package com.flashmall.ai.knowledge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashmall.ai.knowledge.AiKnowledgeStore.KnowledgeChunkInsert;
import com.flashmall.ai.knowledge.AiKnowledgeStore.KnowledgeDoc;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class AiKnowledgeIndexer {

    private static final Logger log = LoggerFactory.getLogger(AiKnowledgeIndexer.class);

    private final AiKnowledgeProperties properties;
    private final AiKnowledgeStore store;
    private final AiEmbeddingResolver embeddingResolver;
    private final ObjectMapper objectMapper;
    private final Object lock = new Object();

    public AiKnowledgeIndexer(AiKnowledgeProperties properties, AiKnowledgeStore store,
                              AiEmbeddingResolver embeddingResolver, ObjectMapper objectMapper) {
        this.properties = properties;
        this.store = store;
        this.embeddingResolver = embeddingResolver;
        this.objectMapper = objectMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void indexOnStartup() {
        try {
            int indexed = indexPendingDocuments();
            if (indexed > 0) {
                log.info("AI knowledge index built for {} document(s)", indexed);
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to build AI knowledge index on startup: {}", ex.getMessage());
        }
    }

    public int indexPendingDocuments() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return 0;
        }
        synchronized (lock) {
            List<KnowledgeDoc> pending = store.findPendingDocs(
                    embeddingResolver.providerName(), embeddingResolver.modelName());
            int indexed = 0;
            for (KnowledgeDoc doc : pending) {
                try {
                    indexDocument(doc);
                    indexed++;
                } catch (RuntimeException ex) {
                    log.warn("Failed to index AI knowledge doc {}: {}", doc.id(), ex.getMessage());
                }
            }
            return indexed;
        }
    }

    public int reindexAll() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return 0;
        }
        synchronized (lock) {
            int indexed = 0;
            for (KnowledgeDoc doc : store.findAllEnabledDocs()) {
                try {
                    indexDocument(doc);
                    indexed++;
                } catch (RuntimeException ex) {
                    log.warn("Failed to reindex AI knowledge doc {}: {}", doc.id(), ex.getMessage());
                }
            }
            return indexed;
        }
    }

    private void indexDocument(KnowledgeDoc doc) {
        List<String> pieces = AiKnowledgeChunker.split(doc.content(),
                properties.chunkSize(), properties.chunkOverlap());
        if (pieces.isEmpty()) {
            pieces = List.of(doc.title());
        }
        List<KnowledgeChunkInsert> rows = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            String piece = pieces.get(i);
            float[] vector = embeddingResolver.embed(doc.title() + "\n" + piece);
            String embeddingJson;
            try {
                embeddingJson = objectMapper.writeValueAsString(vector);
            } catch (JsonProcessingException ex) {
                throw new IllegalStateException("Failed to serialize embedding", ex);
            }
            rows.add(new KnowledgeChunkInsert(i, piece, embeddingJson,
                    embeddingResolver.providerName(), embeddingResolver.modelName(), piece.length()));
        }
        store.replaceChunksAndMarkIndexed(doc.id(), doc.version(), rows);
    }
}
