package com.smartcallcenter.ai.channel;

import com.smartcallcenter.ai.core.ConversationEngine;
import com.smartcallcenter.ai.core.LlmClient;
import com.smartcallcenter.common.Cancellation;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoiceChannelAdapterTest {

    @Test
    void utteranceConvertsToChannelNeutralRetrievalRequest() {
        RetrievalRequest request = VoiceChannelAdapter.fromUtterance("call-1", "退货政策是什么", "trace-1");

        assertEquals(Channel.VOICE, request.channel());
        assertEquals("call-1", request.sessionId());
        assertEquals("退货政策是什么", request.query());
        assertEquals(4, request.topK());
        assertEquals(250L, request.timeoutMs());
        assertEquals("trace-1", request.traceId());
        assertTrue(request.tenantId() == null);
    }

    @Test
    void turnRequestCarriesFallbackCancellationAndToolSpecs() {
        Cancellation cancellation = new Cancellation();
        Map<String, LlmClient.ToolSpec> specs = Map.of(
                "query_order", new LlmClient.ToolSpec("query_order", "查询订单", "{}"));

        ConversationEngine.TurnRequest request = VoiceChannelAdapter.toTurnRequest(
                "call-2", "查订单 20260001", "trace-2", "系统繁忙", cancellation, specs);

        assertEquals(Channel.VOICE, request.channel());
        assertEquals("call-2", request.sessionId());
        assertEquals("查订单 20260001", request.text());
        assertEquals("系统繁忙", request.fallbackText());
        assertSame(cancellation, request.cancellation());
        assertEquals(specs, request.toolSpecs());
        assertEquals("CREATED", request.currentStage());
        assertEquals(250L, request.retrievalTimeoutMs());
    }
}
