package com.smartcallcenter.ai.core;

import com.smartcallcenter.common.Cancellation;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Channel-neutral conversation kernel: intent -> retrieval augmentation -> bounded agent loop. */
@Component
public class ConversationEngine {

    public record TurnRequest(String sessionId, String text, Channel channel, String traceId,
                              String fallbackText, int topK, long retrievalTimeoutMs,
                              Cancellation cancellation, Map<String, LlmClient.ToolSpec> toolSpecs,
                              String currentStage, List<LlmClient.Message> history) {
    }

    public record TurnResult(String text, String intent, Map<String, String> slots, String stage,
                             long retrievalMs, List<String> ragChunkIds, int toolCallCount,
                             boolean degraded, String degradeReason, String indexVersion,
                             String traceId, long latencyMs) {
    }

    private final IntentParser intentParser;
    private final RetrievalAugmentor augmentor;
    private final AgentLoop agentLoop;
    private final TurnMetricsSink metrics;

    public ConversationEngine(IntentParser intentParser, RetrievalAugmentor augmentor,
                              AgentLoop agentLoop, TurnMetricsSink metrics) {
        this.intentParser = intentParser;
        this.augmentor = augmentor;
        this.agentLoop = agentLoop;
        this.metrics = metrics;
    }

    public TurnResult respond(TurnRequest request) {
        long start = System.nanoTime();
        IntentParser.IntentResult intent = intentParser.parse(request.text(), request.currentStage());
        RetrievalAugmentor.Augmentation augmented;
        try {
            augmented = augmentor.augment(request.history(),
                    new RetrievalAugmentor.Query(request.sessionId(), request.text(), request.channel(),
                            request.traceId(), request.topK(), request.retrievalTimeoutMs()));
        } catch (Exception e) {
            augmented = new RetrievalAugmentor.Augmentation(
                    request.history() == null ? List.of() : request.history(),
                    List.of(), 0L, true, "ALL_ARMS_FAILED", "v1", List.of());
        }

        List<LlmClient.Message> messages = new java.util.ArrayList<>(augmented.messages());
        messages.add(new LlmClient.Message("user", request.text() == null ? "" : request.text()));
        AgentLoop.LoopResult loop = agentLoop.run(messages, request.toolSpecs(),
                request.cancellation(), request.fallbackText());

        boolean degraded = augmented.degraded() || loop.degraded();
        String reason = loop.degraded() ? loop.degradeReason() : augmented.degradeReason();
        emitMetrics(request, augmented, loop);

        return new TurnResult(loop.text(), intent.intent(), intent.slots(), intent.stage(),
                augmented.retrievalMs(), augmented.chunkIds(), loop.toolEvents().size(),
                degraded, degraded ? reason : "NONE", augmented.indexVersion(),
                request.traceId(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }

    private void emitMetrics(TurnRequest request, RetrievalAugmentor.Augmentation augmented,
                             AgentLoop.LoopResult loop) {
        try {
            metrics.record(request.sessionId(), "RETRIEVAL_MS", augmented.retrievalMs(),
                    "ms", request.traceId());
            metrics.record(request.sessionId(), "RAG_HIT", augmented.chunkIds().size(),
                    "count", request.traceId());
            metrics.record(request.sessionId(), "TOOL_CALL", loop.toolEvents().size(),
                    "count", request.traceId());
        } catch (Exception ignored) {
            // Telemetry must never break an in-progress conversation turn.
        }
    }
}
