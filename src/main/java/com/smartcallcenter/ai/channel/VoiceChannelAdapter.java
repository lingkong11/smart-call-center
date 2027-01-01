package com.smartcallcenter.ai.channel;

import com.smartcallcenter.ai.core.ConversationEngine;
import com.smartcallcenter.ai.core.LlmClient;
import com.smartcallcenter.common.Cancellation;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;

import java.util.List;
import java.util.Map;

/** Converts a recognized voice utterance into channel-neutral retrieval and conversation requests. */
public final class VoiceChannelAdapter {

    private VoiceChannelAdapter() {
    }

    public static RetrievalRequest fromUtterance(String callId, String text, String traceId) {
        return new RetrievalRequest(null, Channel.VOICE, callId, text,
                4, Map.of(), 250L, traceId);
    }

    public static ConversationEngine.TurnRequest toTurnRequest(String callId, String text,
                                                               String traceId, String fallbackText,
                                                               Cancellation cancellation,
                                                               Map<String, LlmClient.ToolSpec> toolSpecs) {
        return new ConversationEngine.TurnRequest(callId, text, Channel.VOICE, traceId,
                fallbackText, 4, 250L, cancellation,
                toolSpecs == null ? Map.of() : toolSpecs, "CREATED", List.of());
    }
}
