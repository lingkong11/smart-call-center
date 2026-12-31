package com.smartcallcenter.call;

import com.smartcallcenter.ai.AiClientFactory;
import com.smartcallcenter.ai.AsrClient;
import com.smartcallcenter.ai.LlmClient;
import com.smartcallcenter.ai.ToolRegistry;
import com.smartcallcenter.ai.TtsClient;
import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.config.ConfigService;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import com.smartcallcenter.store.service.CallRecordService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CallSessionTest {

    private final CallRecordService store = mock(CallRecordService.class);
    private final EslGateway esl = mock(EslGateway.class);
    private final SessionRegistry registry = new SessionRegistry(new ObjectMapper(), new CallcenterProperties(), store);
    private final String callId = "11111111-2222-3333-4444-555555555555";

    @AfterEach
    void tearDown() {
        registry.executor().shutdownNow();
    }

    private CallSession newSession() {
        return newSession(registry);
    }

    private CallSession newSession(SessionRegistry target) {
        CallRecord record = new CallRecord();
        record.setId(callId);
        record.setDirection("inbound");
        record.setState("CREATED");
        record.setStatus("ACTIVE");
        CallSession session = new CallSession(record, target, esl);
        target.register(session);
        return session;
    }

    private SessionRegistry registryWithAi(AiClientFactory ai, ToolRegistry tools) {
        return new SessionRegistry(new ObjectMapper(), new CallcenterProperties(), store, ai, tools);
    }

    private static AiClientFactory stubFactory(AsrClient asr, LlmClient llm, TtsClient tts) {
        ConfigService config = mock(ConfigService.class);
        when(config.modelSettings()).thenReturn(Map.of());
        return new AiClientFactory(config) {
            @Override public AsrClient asr() { return asr; }
            @Override public LlmClient llm() { return llm; }
            @Override public TtsClient tts() { return tts; }
        };
    }

    private static byte[] loudFrame() {
        byte[] frame = new byte[320];
        for (int i = 0; i < 160; i++) {
            frame[i * 2] = (byte) (5000 & 0xFF);
            frame[i * 2 + 1] = (byte) ((5000 >> 8) & 0xFF);
        }
        return frame;
    }

    private static boolean await(java.util.function.BooleanSupplier condition, long millis) throws Exception {
        long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(10);
        }
        return condition.getAsBoolean();
    }

    @Test
    void answerStartsAudioForkWithBinaryContract() {
        CallSession session = newSession();
        session.onChannelCreate("1001", "1000");
        session.onChannelAnswer();
        verify(esl, org.mockito.Mockito.timeout(1000)).audioForkStart(
                eq(callId), eq("ws://app:8080/audio/" + callId), eq(callId), eq(true), eq(8000));
        assertEquals(CallState.GREETING, session.getState());
    }

    @Test
    void greetingIsSynthesizedThenSessionEntersListening() throws Exception {
        CallSession session = newSession();
        RecordingSink sink = new RecordingSink();
        session.onAudioConnected(sink);
        assertTrue(await(() -> session.getState() == CallState.LISTENING && sink.sentFrames() > 0, 1500));
        assertEquals(0, session.queuedFrames());
        assertEquals(320, sink.lastFrame().length);
    }

    @Test
    void vadOnsetInterruptsPlaybackAndClearsQueue() throws Exception {
        CallSession session = newSession();
        RecordingSink sink = new RecordingSink();
        session.onAudioConnected(sink);
        assertTrue(await(() -> session.queuedFrames() > 0, 1000));

        long t = System.currentTimeMillis();
        byte[] loud = loudFrame();
        session.onPcmFrame(loud, t);
        session.onPcmFrame(loud, t + 40);
        session.onPcmFrame(loud, t + 80);
        session.onPcmFrame(loud, t + 120);

        assertTrue(sink.killed(), "killAudio must be sent to FreeSWITCH");
        verify(esl, atLeastOnce()).audioForkStopPlay(callId);
        verify(store, atLeastOnce()).appendTurn(any());
    }

    @Test
    void vadTailRunsAiPipelineWithToolCallAndRecordsTurns() throws Exception {
        AtomicBoolean asrFinished = new AtomicBoolean(false);
        AsrClient asr = (onPartial, onFinal, onError) -> new AsrClient.Session() {
            @Override public void accept(byte[] pcm) { }
            @Override public void finish() { asrFinished.set(true); onFinal.accept("查订单 20260001"); }
            @Override public void close() { }
        };
        LlmClient llm = (messages, tools, cancellation) -> {
            if (messages.size() > 1 && "tool".equals(messages.get(messages.size() - 1).role())) {
                return new LlmClient.Reply("订单 20260001 已发货", null, null);
            }
            return new LlmClient.Reply(null, "query_order", "{\"key\":\"20260001\"}");
        };
        List<byte[]> ttsFrames = new ArrayList<>();
        TtsClient tts = (text, voice, onFrame, cancellation) -> {
            ttsFrames.add(new byte[320]);
            onFrame.accept(new byte[320]);
        };
        ToolRegistry tools = mock(ToolRegistry.class);
        when(tools.invoke("query_order", "{\"key\":\"20260001\"}"))
                .thenReturn("{\"orders\":[{\"order_no\":\"20260001\",\"status\":\"已发货\"}]}");
        SessionRegistry aiRegistry = registryWithAi(stubFactory(asr, llm, tts), tools);
        CallSession session = newSession(aiRegistry);
        RecordingSink sink = new RecordingSink();
        session.onAudioConnected(sink);
        assertTrue(await(() -> session.getState() == CallState.LISTENING, 1500));

        long t = System.currentTimeMillis();
        byte[] loud = loudFrame();
        session.onPcmFrame(loud, t);
        session.onPcmFrame(loud, t + 40);
        session.onPcmFrame(loud, t + 80);
        session.onPcmFrame(loud, t + 120);
        session.onPcmFrame(new byte[320], t + 800);

        assertTrue(await(() -> asrFinished.get() && !ttsFrames.isEmpty(), 1500));
        List<Turn> turns = new ArrayList<>();
        verify(store, atLeastOnce()).appendTurn(org.mockito.ArgumentMatchers.argThat(turn -> {
            turns.add(turn);
            return true;
        }));
        assertTrue(turns.stream().anyMatch(turn -> "user".equals(turn.getRole()) && turn.getAsrMs() != null));
        assertTrue(turns.stream().anyMatch(turn -> "tool".equals(turn.getRole())
                && "query_order".equals(turn.getToolName())));
        assertTrue(turns.stream().anyMatch(turn -> "assistant".equals(turn.getRole())
                && turn.getLlmMs() != null && turn.getTtsMs() != null));
        aiRegistry.executor().shutdownNow();
    }

    @Test
    void bargeInCancelsActiveGenerationAndMarksTurn() throws Exception {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        TtsClient tts = (text, voice, onFrame, cancellation) -> {
            for (int i = 0; i < 10; i++) {
                if (cancellation.isCancelled()) {
                    cancelled.set(true);
                    return;
                }
                onFrame.accept(new byte[320]);
            }
            while (!cancellation.isCancelled()) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            cancelled.set(true);
        };
        SessionRegistry aiRegistry = registryWithAi(stubFactory(new com.smartcallcenter.ai.OfflineAsrClient(),
                new com.smartcallcenter.ai.OfflineLlmClient(), tts), null);
        CallSession session = newSession(aiRegistry);
        RecordingSink sink = new RecordingSink();
        session.onAudioConnected(sink);

        long t = System.currentTimeMillis();
        byte[] loud = loudFrame();
        session.onPcmFrame(loud, t);
        session.onPcmFrame(loud, t + 40);
        session.onPcmFrame(loud, t + 80);
        session.onPcmFrame(loud, t + 120);

        assertTrue(await(cancelled::get, 1500));
        assertTrue(sink.killed());
        assertEquals(0, session.queuedFrames());
        List<Turn> turns = new ArrayList<>();
        verify(store, atLeastOnce()).appendTurn(org.mockito.ArgumentMatchers.argThat(turn -> {
            turns.add(turn);
            return true;
        }));
        assertTrue(turns.stream().anyMatch(turn -> Boolean.TRUE.equals(turn.getBargeIn())));
        aiRegistry.executor().shutdownNow();
    }

    @Test
    void hangupPersistsEndStateAndStopsAudioFork() {
        CallSession session = newSession();
        session.onChannelAnswer();
        session.onHangup("NORMAL_CLEARING");
        assertEquals(CallState.ENDED, session.getState());
        assertTrue(session.isEnded());
        assertEquals("NORMAL_CLEARING", session.getRecord().getEndReason());
        verify(esl).audioForkStop(callId);
        assertEquals(0, registry.activeCount());
    }

    @Test
    void toneFramesMatchTwentyMillisecondContract() {
        byte[][] tone = CallSession.generateTone(8000, 320, 20);
        assertEquals(20, tone.length);
        assertEquals(320, tone[0].length);
    }

    private static class RecordingSink implements AudioSink {
        private int sentFrames;
        private byte[] lastFrame;
        private boolean killed;

        @Override public void sendPcm(byte[] frame) { sentFrames++; lastFrame = frame; }
        @Override public void sendText(String json) { }
        @Override public void killAudio() { killed = true; }
        @Override public boolean isOpen() { return true; }
        int sentFrames() { return sentFrames; }
        byte[] lastFrame() { return lastFrame; }
        boolean killed() { return killed; }
    }
}
