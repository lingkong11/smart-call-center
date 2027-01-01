package com.smartcallcenter.knowledge.api;

import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Fallback retriever overridden by the hybrid implementation through @Primary. */
@Component
@Order(100)
public class NoOpKnowledgeRetriever implements KnowledgeRetriever {

    @Override
    public RetrievalResponse retrieve(RetrievalRequest request) {
        return RetrievalResponse.empty(RetrievalContract.DegradeReason.ALL_ARMS_FAILED.name(),
                0L, request.traceId());
    }
}
