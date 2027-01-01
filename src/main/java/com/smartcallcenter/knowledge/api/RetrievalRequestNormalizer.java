package com.smartcallcenter.knowledge.api;

import com.smartcallcenter.integration.TraceContext;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.security.TenantContext;
import org.springframework.stereotype.Component;

/** Enforces tenant ownership and bounded defaults before any retriever sees a request. */
@Component
public class RetrievalRequestNormalizer {

    public static final int DEFAULT_TOP_K = 4;
    public static final long DEFAULT_TIMEOUT_MS = 250L;

    public RetrievalRequest normalize(RetrievalRequest request) {
        if (request == null || request.query() == null || request.query().isBlank()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        if (request.query().length() > 32768) {
            throw new IllegalArgumentException("query exceeds token limit");
        }
        long tenantId = TenantContext.get();
        if (request.tenantId() != null && request.tenantId() != tenantId) {
            throw new TenantMismatchException("tenant_id does not match authenticated context");
        }
        int topK = request.topK() <= 0 ? DEFAULT_TOP_K : Math.min(8, request.topK());
        long timeoutMs = request.timeoutMs() <= 0 ? DEFAULT_TIMEOUT_MS
                : Math.min(DEFAULT_TIMEOUT_MS, Math.max(50L, request.timeoutMs()));
        String traceId = request.traceId() == null || request.traceId().isBlank()
                ? TraceContext.current() : request.traceId();
        return new RetrievalRequest(tenantId,
                request.channel() == null ? Channel.API : request.channel(),
                request.sessionId(), request.query().trim(), topK,
                request.filters() == null ? java.util.Map.of() : request.filters(),
                timeoutMs, traceId);
    }
}
