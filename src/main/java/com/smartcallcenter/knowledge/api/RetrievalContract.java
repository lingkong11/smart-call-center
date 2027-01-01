package com.smartcallcenter.knowledge.api;

import java.util.List;
import java.util.Map;

/** Channel-neutral retrieval contract shared by voice, IM and API callers. */
public final class RetrievalContract {

    private RetrievalContract() {
    }

    public enum Channel {
        VOICE, IM, API
    }

    public enum DegradeReason {
        NONE, EMBEDDING_UNAVAILABLE, EMBEDDING_TIMEOUT,
        PG_TIMEOUT, PG_ERROR, ES_TIMEOUT, ES_ERROR,
        ALL_ARMS_FAILED, DEADLINE_EXCEEDED, RAG_DISABLED
    }

    public record Hit(String chunkId, String docId, String content,
                      double score, String source, Map<String, Object> metadata) {
    }

    public record RetrievalRequest(Long tenantId, Channel channel, String sessionId,
                                   String query, int topK, Map<String, Object> filters,
                                   long timeoutMs, String traceId) {
    }

    public record RetrievalResponse(List<Hit> hits, boolean degraded, String degradeReason,
                                    long latencyMs, String traceId, String indexVersion) {
        public static RetrievalResponse empty(String reason, long latencyMs, String traceId) {
            return new RetrievalResponse(List.of(), true, reason, latencyMs, traceId, "v1");
        }
    }
}
