package com.smartcallcenter.ai.core;

import com.smartcallcenter.ai.channel.VoiceChannelAdapter;
import com.smartcallcenter.ai.tool.ToolExecutor;
import com.smartcallcenter.common.Cancellation;
import com.smartcallcenter.knowledge.api.KnowledgeRetriever;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class RetrievalAugmentorTest {

    @Autowired
    private RetrievalAugmentor augmentor;

    @Autowired
    private ConversationEngine engine;

    @MockitoBean(name = "hybridRetriever")
    private KnowledgeRetriever retriever;

    @Autowired
    private LlmClient llm;

    @Autowired
    private ToolExecutor tools;

    @Autowired
    private RecordingMetricsSink metrics;

    @TestConfiguration
    static class KernelStubs {
        @Bean
        @Primary
        LlmClient llmClientMock() {
            return mock(LlmClient.class);
        }

        @Bean
        @Primary
        ToolExecutor toolExecutorMock() {
            return mock(ToolExecutor.class);
        }

        @Bean
        @Primary
        TurnMetricsSink recordingMetricsSink() {
            return new RecordingMetricsSink();
        }
    }

    static class RecordingMetricsSink implements TurnMetricsSink {
        final List<String> records = new CopyOnWriteArrayList<>();

        @Override
        public void record(String sessionId, String metric, double value, String unit, String traceId) {
            records.add(metric + ":" + value + ":" + traceId);
        }
    }

    @BeforeEach
    void resetStubs() {
        org.mockito.Mockito.reset(llm, tools);
        metrics.records.clear();
    }

    @Test
    void injectsHitsBeforeLlmAndRespectsContextBudget() {
        List<Hit> hits = List.of(
                hit("chunk-1", "退货政策：签收后七日内可退货。"),
                hit("chunk-2", "配送时效：同城次日达，跨城两日达。"),
                hit("chunk-3", "发票说明：订单完成后可开具电子发票。"));
        when(retriever.retrieve(any())).thenReturn(
                new RetrievalResponse(hits, false, "NONE", 18L, "trace-rag", "v2"));

        RetrievalAugmentor.Augmentation result = augmentor.augment(
                List.of(new LlmClient.Message("user", "退货怎么办")),
                new RetrievalAugmentor.Query("call-1", "退货怎么办", Channel.VOICE, "trace-rag", 4, 250L));

        assertEquals(2, result.messages().size());
        assertEquals("system", result.messages().get(0).role());
        String context = result.messages().get(0).content();
        assertTrue(context.contains("chunkId=chunk-1"), context);
        assertTrue(context.length() <= RetrievalAugmentor.MAX_CONTEXT_CHARS + 60,
                "context budget exceeded: " + context.length());
        assertEquals(List.of("chunk-1", "chunk-2", "chunk-3"), result.chunkIds());
        assertEquals("v2", result.indexVersion());
        assertFalse(result.degraded());
        assertTrue(result.retrievalMs() >= 0);
    }

    @Test
    void conversationEngineRecordsIntentSlotsToolCallsAndRetrievalMetrics() {
        when(retriever.retrieve(any())).thenReturn(new RetrievalResponse(
                List.of(hit("chunk-9", "订单 20260001 已发货")), false, "NONE", 12L, "trace-engine", "v3"));
        List<List<LlmClient.Message>> seen = new ArrayList<>();
        when(llm.complete(anyList(), anyMap(), any())).thenAnswer(inv -> {
            List<LlmClient.Message> messages = inv.getArgument(0);
            seen.add(new ArrayList<>(messages));
            boolean hasToolResult = messages.stream().anyMatch(m -> "tool".equals(m.role()));
            if (!hasToolResult && !inv.<Map<String, LlmClient.ToolSpec>>getArgument(1).isEmpty()) {
                return new LlmClient.Reply("", "query_order", "{\"key\":\"20260001\"}");
            }
            return new LlmClient.Reply("订单 20260001 已发货，预计明日送达", null, null);
        });
        when(tools.invoke("query_order", "{\"key\":\"20260001\"}"))
                .thenReturn("{\"orders\":[{\"status\":\"已发货\"}]}");

        ConversationEngine.TurnRequest request = VoiceChannelAdapter.toTurnRequest(
                "call-9", "查询订单 20260001", "trace-engine", "兜底文案",
                new Cancellation(), Map.of("query_order",
                        new LlmClient.ToolSpec("query_order", "查询订单", "{}")));
        ConversationEngine.TurnResult result = engine.respond(request);

        assertFalse(result.degraded());
        assertEquals("NONE", result.degradeReason());
        assertEquals("ORDER_QUERY", result.intent());
        assertEquals("20260001", result.slots().get("order_no"));
        assertEquals("RESOLVING", result.stage());
        assertEquals(List.of("chunk-9"), result.ragChunkIds());
        assertEquals(1, result.toolCallCount());
        assertEquals("v3", result.indexVersion());
        assertTrue(seen.get(0).get(0).content().contains("chunkId=chunk-9"));
        assertTrue(metrics.records.stream().anyMatch(r -> r.startsWith("RETRIEVAL_MS:") && r.endsWith(":trace-engine")));
        assertTrue(metrics.records.stream().anyMatch(r -> r.startsWith("RAG_HIT:1.0:")),
                "metrics=" + metrics.records);
        assertTrue(metrics.records.stream().anyMatch(r -> r.startsWith("TOOL_CALL:1.0:")));
    }

    @Test
    void retrievalDegradationStillReturnsBasicLoopReply() {
        when(retriever.retrieve(any())).thenReturn(
                RetrievalResponse.empty("ALL_ARMS_FAILED", 9L, "trace-degrade"));
        when(llm.complete(anyList(), anyMap(), any()))
                .thenReturn(new LlmClient.Reply("基础闭环回复", null, null));

        ConversationEngine.TurnResult result = engine.respond(VoiceChannelAdapter.toTurnRequest(
                "call-10", "你们营业时间", "trace-degrade", "兜底文案",
                new Cancellation(), Map.of()));

        assertTrue(result.degraded());
        assertEquals("ALL_ARMS_FAILED", result.degradeReason());
        assertEquals("基础闭环回复", result.text());
        assertTrue(result.ragChunkIds().isEmpty());
    }

    private static Hit hit(String chunkId, String content) {
        return new Hit(chunkId, "doc-1", content, 0.8, "PG+ES", Map.of("indexVersion", "v2"));
    }
}
