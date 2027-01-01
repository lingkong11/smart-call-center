package com.smartcallcenter.common;

import java.util.concurrent.atomic.AtomicBoolean;

/** Per-turn cancellation token shared by ASR, LLM and TTS tasks of one call. */
public final class Cancellation {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public void cancel() {
        cancelled.set(true);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void throwIfCancelled() {
        if (cancelled.get()) {
            throw new IllegalStateException("cancelled");
        }
    }
}
