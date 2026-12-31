package com.smartcallcenter.ai;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineAiClientsTest {

    @Test
    void offlineTtsGeneratesTwentyMillisecondPcmFrames() {
        OfflineTtsClient tts = new OfflineTtsClient();
        List<byte[]> frames = new ArrayList<>();
        tts.synthesize("您好，我是智能语音助手", "default", frames::add, new Cancellation());
        assertEquals(20, frames.size());
        for (byte[] frame : frames) {
            assertEquals(320, frame.length);
        }
        boolean hasSignal = false;
        for (byte b : frames.get(5)) {
            hasSignal |= b != 0;
        }
        assertTrue(hasSignal);
    }

    @Test
    void cancellationStopsTtsFrames() {
        OfflineTtsClient tts = new OfflineTtsClient();
        Cancellation cancellation = new Cancellation();
        List<byte[]> frames = new ArrayList<>();
        tts.synthesize("长文本", "default", frame -> {
            frames.add(frame);
            cancellation.cancel();
        }, cancellation);
        assertTrue(frames.size() < 20);
    }

    @Test
    void offlineLlmDetectsTransferIntent() {
        LlmClient.Reply reply = new OfflineLlmClient().complete(
                List.of(new LlmClient.Message("user", "我要转人工")),
                ToolRegistry.QUERY_ORDER_ONLY, new Cancellation());
        assertTrue(reply.text().contains("[TRANSFER]"), reply.text());
        assertEquals(null, reply.toolName());
    }

    @Test
    void offlineLlmEmitsQueryOrderToolCall() {
        LlmClient.Reply reply = new OfflineLlmClient().complete(
                List.of(new LlmClient.Message("user", "帮我查一下订单 20260001")),
                ToolRegistry.QUERY_ORDER_ONLY, new Cancellation());
        assertEquals("query_order", reply.toolName());
        assertTrue(reply.toolArgs().contains("20260001"), reply.toolArgs());
    }

    @Test
    void offlineAsrFinalizesEmptyOnFinish() {
        OfflineAsrClient asr = new OfflineAsrClient();
        AtomicReference<String> finalText = new AtomicReference<>();
        AsrClient.Session session = asr.open(text -> { }, finalText::set, error -> { });
        session.accept(new byte[320]);
        session.finish();
        session.close();
        assertNotNull(finalText.get());
        assertEquals("", finalText.get());
    }

    @Test
    void cancellationIsSticky() {
        Cancellation cancellation = new Cancellation();
        assertFalse(cancellation.isCancelled());
        cancellation.cancel();
        assertTrue(cancellation.isCancelled());
    }
}
