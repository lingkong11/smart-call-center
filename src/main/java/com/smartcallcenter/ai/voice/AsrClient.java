package com.smartcallcenter.ai.voice;

import java.util.function.Consumer;

/** Streams 20 ms s16le mono PCM upstream and emits partial and final transcripts. */
public interface AsrClient {

    Session open(Consumer<String> onPartial, Consumer<String> onFinal, Consumer<Throwable> onError);

    interface Session extends AutoCloseable {
        void accept(byte[] pcm);

        /** Flushes buffered speech at a VAD tail point. */
        void finish();

        @Override
        void close();
    }
}
