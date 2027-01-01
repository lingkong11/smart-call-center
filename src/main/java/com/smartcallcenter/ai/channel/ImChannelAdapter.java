package com.smartcallcenter.ai.channel;

import com.smartcallcenter.integration.TraceContext;
import com.smartcallcenter.knowledge.api.KnowledgeRetriever;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import com.smartcallcenter.knowledge.api.RetrievalRequestNormalizer;
import org.springframework.stereotype.Component;

/** Minimal IM adapter: translates text messages into the shared retrieval contract. */
@Component
public class ImChannelAdapter {

    private final KnowledgeRetriever retriever;
    private final RetrievalRequestNormalizer normalizer;

    public ImChannelAdapter(KnowledgeRetriever retriever, RetrievalRequestNormalizer normalizer) {
        this.retriever = retriever;
        this.normalizer = normalizer;
    }

    public RetrievalResponse retrieve(String sessionId, String message) {
        RetrievalRequest request = new RetrievalRequest(null, Channel.IM, sessionId, message,
                4, java.util.Map.of(), 250L, TraceContext.current());
        return retriever.retrieve(normalizer.normalize(request));
    }

    public String reply(String sessionId, String message) {
        RetrievalResponse response = retrieve(sessionId, message);
        if (response.hits().isEmpty()) {
            return "未检索到相关知识，请补充问题描述。";
        }
        Hit first = response.hits().get(0);
        return first.content();
    }
}
