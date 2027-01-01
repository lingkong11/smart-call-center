package com.smartcallcenter.ai.voice;

import com.smartcallcenter.common.Cancellation;

import java.util.function.Consumer;

/** Streaming text-to-speech that emits 20 ms s16le mono PCM frames. */
public interface TtsClient {

    void synthesize(String text, String voice, Consumer<byte[]> onFrame, Cancellation cancellation);
}
