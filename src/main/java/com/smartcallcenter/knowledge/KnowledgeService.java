package com.smartcallcenter.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smartcallcenter.integration.Sanitizer;
import com.smartcallcenter.security.TenantContext;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ingests txt/md documents into PostgreSQL (source of truth) and Elasticsearch (derived index). */
@Service
public class KnowledgeService {

    public record IngestResult(long docId, String docKey, int version, int chunkCount,
                               boolean duplicate, boolean esSynced) {
    }

    public record ReindexResult(long docId, int chunkCount, boolean esSynced) {
    }

    private final KnowledgeDocMapper docMapper;
    private final KnowledgeChunkMapper chunkMapper;
    private final EmbeddingClient embeddingClient;
    private final EsIndexClient esIndexClient;
    private final ObjectMapper objectMapper;

    public KnowledgeService(KnowledgeDocMapper docMapper, KnowledgeChunkMapper chunkMapper,
                            EmbeddingClient embeddingClient, EsIndexClient esIndexClient,
                            ObjectMapper objectMapper) {
        this.docMapper = docMapper;
        this.chunkMapper = chunkMapper;
        this.embeddingClient = embeddingClient;
        this.esIndexClient = esIndexClient;
        this.objectMapper = objectMapper;
    }

    /** Idempotent on docKey + content; new content creates the next version and replaces chunks. */
    public IngestResult ingest(String docKey, String title, String content) {
        if (docKey == null || docKey.isBlank() || content == null || content.isBlank()) {
            throw new IllegalArgumentException("docKey and content are required");
        }
        String hash = Sanitizer.sha256(content);
        KnowledgeDoc previous = docMapper.selectOne(new LambdaQueryWrapper<KnowledgeDoc>()
                .eq(KnowledgeDoc::getDocKey, docKey.trim())
                .orderByDesc(KnowledgeDoc::getVersion)
                .last("LIMIT 1"));
        if (previous != null && hash.equals(previous.getContentHash())) {
            int count = Math.toIntExact(chunkMapper.selectCount(new LambdaQueryWrapper<KnowledgeChunk>()
                    .eq(KnowledgeChunk::getDocId, previous.getId())));
            return new IngestResult(previous.getId(), previous.getDocKey(), previous.getVersion(),
                    count, true, Boolean.TRUE.equals(previous.getEsSynced()));
        }

        KnowledgeDoc doc = new KnowledgeDoc();
        doc.setDocKey(docKey.trim());
        doc.setTitle(title == null || title.isBlank() ? docKey.trim() : title.trim());
        doc.setVersion(previous == null ? 1 : previous.getVersion() + 1);
        doc.setContentHash(hash);
        doc.setStatus("ACTIVE");
        doc.setEsSynced(false);
        docMapper.insert(doc);

        List<Chunker.Chunk> chunks = Chunker.split(content);
        List<KnowledgeChunk> inserted = new ArrayList<>();
        for (Chunker.Chunk chunk : chunks) {
            KnowledgeChunk row = new KnowledgeChunk();
            row.setDocId(doc.getId());
            row.setChunkIndex(chunk.index());
            row.setContent(chunk.content());
            row.setEmbedding(embeddingClient.embed(chunk.content()).literal());
            row.setMetadata(metadata(doc));
            chunkMapper.insert(row);
            inserted.add(row);
        }

        boolean synced = syncEs(doc, inserted);
        doc.setEsSynced(synced);
        docMapper.updateById(doc);
        return new IngestResult(doc.getId(), doc.getDocKey(), doc.getVersion(), inserted.size(), false, synced);
    }

    /** Rebuilds the derived Elasticsearch index from PostgreSQL chunks for one document. */
    public ReindexResult reindex(long docId) {
        KnowledgeDoc doc = docMapper.selectById(docId);
        if (doc == null) {
            throw new IllegalArgumentException("knowledge document not found: " + docId);
        }
        return rebuild(doc);
    }

    /** Rebuilds all active documents in the current tenant; used after ES index loss. */
    public int reindexAll() {
        List<KnowledgeDoc> docs = docMapper.selectList(new LambdaQueryWrapper<KnowledgeDoc>()
                .eq(KnowledgeDoc::getStatus, "ACTIVE"));
        int synced = 0;
        for (KnowledgeDoc doc : docs) {
            if (rebuild(doc).esSynced()) {
                synced++;
            }
        }
        return synced;
    }

    public KnowledgeDoc getDoc(long docId) {
        return docMapper.selectById(docId);
    }

    public List<KnowledgeChunk> listChunks(long docId) {
        return chunkMapper.selectList(new LambdaQueryWrapper<KnowledgeChunk>()
                .eq(KnowledgeChunk::getDocId, docId)
                .orderByAsc(KnowledgeChunk::getChunkIndex));
    }

    private ReindexResult rebuild(KnowledgeDoc doc) {
        List<KnowledgeChunk> chunks = listChunks(doc.getId());
        boolean synced = syncEs(doc, chunks);
        doc.setEsSynced(synced);
        docMapper.updateById(doc);
        return new ReindexResult(doc.getId(), chunks.size(), synced);
    }

    private boolean syncEs(KnowledgeDoc doc, List<KnowledgeChunk> chunks) {
        long tenantId = TenantContext.get();
        try {
            esIndexClient.ensureIndex();
            try {
                esIndexClient.deleteDoc(doc.getId(), tenantId);
            } catch (Exception ignored) {
                // A missing index or absent document must not block rebuilding from PostgreSQL.
            }
            for (KnowledgeChunk chunk : chunks) {
                esIndexClient.indexChunk(doc, chunk, tenantId);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String metadata(KnowledgeDoc doc) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("docKey", doc.getDocKey());
        meta.put("title", doc.getTitle());
        meta.put("version", doc.getVersion());
        return objectMapper.writeValueAsString(meta);
    }
}
