package com.smartcallcenter.media;

/**
 * RMS energy VAD over 8 kHz s16le mono 20 ms frames.
 * Detects speech onset after {@code speechStartMs} of energy above
 * {@code rmsThreshold}, and end of speech after {@code tailSilenceMs}.
 */
public class BargeInVad {

    public enum Event {
        NONE, SPEECH_START, SPEECH_END
    }

    private final double rmsThreshold;
    private final long speechStartMs;
    private final long tailSilenceMs;
    private long firstLoudAt = -1;
    private long lastLoudAt = -1;
    private boolean speaking;

    public BargeInVad(double rmsThreshold, long speechStartMs, long tailSilenceMs) {
        this.rmsThreshold = rmsThreshold;
        this.speechStartMs = speechStartMs;
        this.tailSilenceMs = tailSilenceMs;
    }

    public Event onFrame(byte[] pcm, long nowMs) {
        boolean loud = rms(pcm) >= rmsThreshold;
        if (!speaking) {
            if (loud) {
                if (firstLoudAt < 0) {
                    firstLoudAt = nowMs;
                }
                if (nowMs - firstLoudAt >= speechStartMs) {
                    speaking = true;
                    lastLoudAt = nowMs;
                    return Event.SPEECH_START;
                }
            } else {
                firstLoudAt = -1;
            }
            return Event.NONE;
        }
        if (loud) {
            lastLoudAt = nowMs;
            return Event.NONE;
        }
        if (nowMs - lastLoudAt >= tailSilenceMs) {
            speaking = false;
            firstLoudAt = -1;
            lastLoudAt = -1;
            return Event.SPEECH_END;
        }
        return Event.NONE;
    }

    public boolean isSpeaking() {
        return speaking;
    }

    public void reset() {
        speaking = false;
        firstLoudAt = -1;
        lastLoudAt = -1;
    }

    /** RMS amplitude of signed 16-bit little-endian PCM; odd trailing byte ignored. */
    public static double rms(byte[] pcm) {
        if (pcm == null || pcm.length < 2) {
            return 0.0;
        }
        int samples = pcm.length / 2;
        double sumSquares = 0.0;
        for (int i = 0; i < samples; i++) {
            int offset = i * 2;
            int sample = (pcm[offset] & 0xFF) | ((pcm[offset + 1] & 0xFF) << 8);
            if (sample >= 0x8000) {
                sample -= 0x10000;
            }
            sumSquares += (double) sample * sample;
        }
        return Math.sqrt(sumSquares / samples);
    }
}
