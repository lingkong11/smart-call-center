package com.smartcallcenter.call;

import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.service.CallRecordService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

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
        CallRecord record = new CallRecord();
        record.setId(callId);
        record.setDirection("inbound");
        record.setState("CREATED");
        record.setStatus("ACTIVE");
        CallSession session = new CallSession(record, registry, esl);
        registry.register(session);
        return session;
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
    void connectedQueuesVerificationToneAndSendsPcm() throws Exception {
        CallSession session = newSession();
        RecordingSink sink = new RecordingSink();
        session.onAudioConnected(sink);
        assertTrue(session.queuedFrames() > 0);
        Thread.sleep(120);
        assertTrue(sink.sentFrames() > 0, "playback drain should send PCM frames");
        assertEquals(320, sink.lastFrame().length);
    }

    @Test
    void vadOnsetInterruptsPlaybackAndClearsQueue() {
        CallSession session = newSession();
        RecordingSink sink = new RecordingSink();
        session.onAudioConnected(sink);
        assertTrue(session.queuedFrames() > 0);

        byte[] loud = new byte[320];
        for (int i = 0; i < 160; i++) {
            loud[i * 2] = (byte) (5000 & 0xFF);
            loud[i * 2 + 1] = (byte) ((5000 >> 8) & 0xFF);
        }
        long t = System.currentTimeMillis();
        session.onPcmFrame(loud, t);
        session.onPcmFrame(loud, t + 40);
        session.onPcmFrame(loud, t + 80);
        session.onPcmFrame(loud, t + 120);

        assertTrue(sink.killed(), "killAudio must be sent to FreeSWITCH");
        verify(esl, atLeastOnce()).audioForkStopPlay(callId);
        verify(store, atLeastOnce()).appendTurn(any());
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
