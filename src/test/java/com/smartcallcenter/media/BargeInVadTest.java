package com.smartcallcenter.media;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BargeInVadTest {

    private static byte[] pcm(short amplitude) {
        byte[] frame = new byte[320];
        for (int i = 0; i < 160; i++) {
            frame[i * 2] = (byte) (amplitude & 0xFF);
            frame[i * 2 + 1] = (byte) ((amplitude >> 8) & 0xFF);
        }
        return frame;
    }

    @Test
    void rmsOfSilenceAndLoudSignal() {
        assertEquals(0.0, BargeInVad.rms(pcm((short) 0)), 0.001);
        assertEquals(5000.0, BargeInVad.rms(pcm((short) 5000)), 0.001);
        assertEquals(0.0, BargeInVad.rms(new byte[]{1}), 0.001);
    }

    @Test
    void detectsSpeechStartAfterConfiguredDurationAndSpeechEndAfterTailSilence() {
        BargeInVad vad = new BargeInVad(600, 120, 600);
        byte[] loud = pcm((short) 3000);
        byte[] quiet = pcm((short) 50);

        assertEquals(BargeInVad.Event.NONE, vad.onFrame(loud, 0));
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(loud, 40));
        assertEquals(BargeInVad.Event.SPEECH_START, vad.onFrame(loud, 120));
        assertTrue(vad.isSpeaking());

        assertEquals(BargeInVad.Event.NONE, vad.onFrame(quiet, 160));
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(quiet, 700));
        assertEquals(BargeInVad.Event.SPEECH_END, vad.onFrame(quiet, 760));
        assertTrue(!vad.isSpeaking());
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(loud, 800));
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(loud, 840));
        assertEquals(BargeInVad.Event.SPEECH_START, vad.onFrame(loud, 920));
        assertTrue(vad.isSpeaking());
    }

    @Test
    void shortBurstDoesNotTriggerSpeechStart() {
        BargeInVad vad = new BargeInVad(600, 120, 600);
        byte[] loud = pcm((short) 3000);
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(loud, 0));
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(loud, 40));
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(pcm((short) 0), 80));
        assertEquals(BargeInVad.Event.NONE, vad.onFrame(loud, 120));
    }
}
