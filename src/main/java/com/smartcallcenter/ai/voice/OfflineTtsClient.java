package com.smartcallcenter.ai.voice;

import com.smartcallcenter.common.Cancellation;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;

/**
 * No-credential TTS fallback: streams a pre-recorded 8 kHz s16le mono PCM clip
 * (or a short 440 Hz tone when no clip is bundled) in 20 ms / 320-byte frames.
 * Frames are paced in real time so the bounded playback queue never overflows.
 */
public class OfflineTtsClient implements TtsClient {

    private static final int FRAME_BYTES = 320;
    private static final int SAMPLES_PER_FRAME = FRAME_BYTES / 2;
    private static final int SAMPLE_RATE = 8000;
    private static final int FRAME_INTERVAL_MS = 20;
    private static final String VOICE_RESOURCE = "/audio/offline-voice.pcm";

    private final byte[] pcm;

    public OfflineTtsClient() {
        this(loadVoiceResource());
    }

    public OfflineTtsClient(byte[] pcm8kS16leMono) {
        this.pcm = pcm8kS16leMono == null ? new byte[0] : pcm8kS16leMono;
    }

    /** Length of the bundled pre-recorded PCM in bytes (0 means tone fallback). */
    public int pcmBytes() {
        return pcm.length;
    }

    @Override
    public void synthesize(String text, String voice, Consumer<byte[]> onFrame, Cancellation cancellation) {
        if (pcm.length > 0) {
            synthesizeRecording(onFrame, cancellation);
            return;
        }
        synthesizeTone(onFrame, cancellation);
    }

    private void synthesizeRecording(Consumer<byte[]> onFrame, Cancellation cancellation) {
        for (int offset = 0; offset < pcm.length; offset += FRAME_BYTES) {
            if (cancellation.isCancelled()) {
                return;
            }
            byte[] frame = new byte[FRAME_BYTES];
            int length = Math.min(FRAME_BYTES, pcm.length - offset);
            System.arraycopy(pcm, offset, frame, 0, length);
            onFrame.accept(frame);
            if (cancellation.isCancelled()) {
                return;
            }
            try {
                Thread.sleep(FRAME_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void synthesizeTone(Consumer<byte[]> onFrame, Cancellation cancellation) {
        int frames = 20;
        for (int f = 0; f < frames; f++) {
            if (cancellation.isCancelled()) {
                return;
            }
            byte[] frame = new byte[FRAME_BYTES];
            for (int i = 0; i < SAMPLES_PER_FRAME; i++) {
                int n = f * SAMPLES_PER_FRAME + i;
                double envelope = Math.min(1.0, n / 800.0)
                        * Math.min(1.0, (frames * SAMPLES_PER_FRAME - n) / 800.0);
                short sample = (short) (Math.sin(2 * Math.PI * 440 * n / SAMPLE_RATE) * 6000 * envelope);
                frame[i * 2] = (byte) (sample & 0xFF);
                frame[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
            }
            onFrame.accept(frame);
        }
    }

    private static byte[] loadVoiceResource() {
        try (InputStream in = OfflineTtsClient.class.getResourceAsStream(VOICE_RESOURCE)) {
            return in == null ? new byte[0] : in.readAllBytes();
        } catch (IOException e) {
            return new byte[0];
        }
    }
}
