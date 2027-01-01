package com.smartcallcenter.ai.channel;

import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;

/** Converts a recognized voice utterance into the channel-neutral retrieval request. */
public final class VoiceChannelAdapter {

    private VoiceChannelAdapter() {
    }

    public static RetrievalRequest fromUtterance(String callId, String text, String traceId) {
        return new RetrievalRequest(null, Channel.VOICE, callId, text,
                4, java.util.Map.of(), 250L, traceId);
    }
}
