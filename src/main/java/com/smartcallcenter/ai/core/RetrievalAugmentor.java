package com.smartcallcenter.ai.core;

import com.smartcallcenter.knowledge.api.KnowledgeRetriever;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Injects knowledge hits into LLM messages before generation; channel-neutral by construction. */
@Component
public class RetrievalAugmentor {

    /** Conservative context budget (~1500 tokens for mixed Chinese/ASCII knowledge snippets). */
    public static final int MAX_CONTEXT_CHARS = 1500;

    public record Augmentation(List<LlmClient.Message> messages, List<String> chunkIds,
                               long retrievalMs, boolean degraded, String degradeReason,
                               String indexVersion, List<Hit> hits) {
    }

    public record Query(String sessionId, String text, Channel channel, String traceId,
                        int topK, long timeoutMs) {
    }

    private final KnowledgeRetriever retriever;

    public RetrievalAugmentor(KnowledgeRetriever retriever) {
        this.retriever = retriever;
    }

    public Augmentation augment(List<LlmClient.Message> history, Query query) {
        RetrievalRequest request = new RetrievalRequest(null, query.channel(), query.sessionId(),
                query.text(), query.topK(), Map.of(), query.timeoutMs(), query.traceId());
        long start = System.nanoTime();
        RetrievalResponse response = retriever.retrieve(request);
        long retrievalMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        List<String> chunkIds = response.hits().stream().map(Hit::chunkId).toList();
        String context = buildContext(response.hits());

        List<LlmClient.Message> messages = new ArrayList<>();
        if (!context.isEmpty()) {
            messages.add(new LlmClient.Message("system",
                    "以下是检索到的知识片段，请优先依据其回答；若不足以回答请如实说明。\n" + context));
        }
        if (history != null) {
            messages.addAll(history);
        }
        return new Augmentation(messages, chunkIds, retrievalMs,
                response.degraded(), response.degradeReason(), response.indexVersion(), response.hits());
    }

    public static String buildContext(List<Hit> hits) {
        if (hits == null || hits.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Hit hit : hits) {
            String block = "【chunkId=" + hit.chunkId() + " docId=" + hit.docId() + "】\n"
                    + hit.content() + "\n";
            if (sb.length() + block.length() > MAX_CONTEXT_CHARS) {
                if (sb.isEmpty()) {
                    sb.append(block, 0, Math.min(block.length(), MAX_CONTEXT_CHARS));
                }
                break;
            }
            sb.append(block);
        }
        return sb.toString();
    }
}
