package com.smartcallcenter.ai;

import java.util.function.Consumer;

/** No-credential TTS fallback: emits a short 440 Hz tone so the voice path stays audible. */
public class OfflineTtsClient implements TtsClient {

    @Override
    public void synthesize(String text, String voice, Consumer<byte[]> onFrame, Cancellation cancellation) {
        int frames = 20;
        int samplesPerFrame = 160;
        for (int f = 0; f < frames; f++) {
            if (cancellation.isCancelled()) {
                return;
            }
            byte[] frame = new byte[320];
            for (int i = 0; i < samplesPerFrame; i++) {
                int n = f * samplesPerFrame + i;
                double envelope = Math.min(1.0, n / 800.0) * Math.min(1.0, (frames * samplesPerFrame - n) / 800.0);
                short sample = (short) (Math.sin(2 * Math.PI * 440 * n / 8000) * 6000 * envelope);
                frame[i * 2] = (byte) (sample & 0xFF);
                frame[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
            }
            onFrame.accept(frame);
        }
    }
}
