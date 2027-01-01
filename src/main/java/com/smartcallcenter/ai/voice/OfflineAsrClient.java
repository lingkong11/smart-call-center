package com.smartcallcenter.ai.voice;

import java.util.function.Consumer;

/** No-credential ASR fallback: accepts PCM and emits an empty final at each VAD tail point. */
public class OfflineAsrClient implements AsrClient {

    @Override
    public Session open(Consumer<String> onPartial, Consumer<String> onFinal, Consumer<Throwable> onError) {
        return new Session() {
            @Override
            public void accept(byte[] pcm) {
                // Offline mode has no speech recognizer; CallSession still drives VAD and turns.
            }

            @Override
            public void finish() {
                onFinal.accept("");
            }

            @Override
            public void close() {
            }
        };
    }
}
