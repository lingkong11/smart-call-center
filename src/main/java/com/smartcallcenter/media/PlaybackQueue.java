package com.smartcallcenter.media;

import java.util.ArrayDeque;

/**
 * Bounded FIFO of 20 ms PCM frames. Oldest frames are dropped on overflow so a
 * stalled socket never grows memory without bound; {@link #clear()} is called on
 * barge-in together with {@code killAudio} for zero-tail interruption.
 */
public class PlaybackQueue {

    private final int maxFrames;
    private final ArrayDeque<byte[]> frames = new ArrayDeque<>();
    private long droppedFrames;

    public PlaybackQueue(int maxFrames) {
        if (maxFrames < 1) {
            throw new IllegalArgumentException("maxFrames must be >= 1");
        }
        this.maxFrames = maxFrames;
    }

    public synchronized boolean offer(byte[] frame) {
        if (frame == null || frame.length == 0) {
            return false;
        }
        while (frames.size() >= maxFrames) {
            frames.pollFirst();
            droppedFrames++;
        }
        return frames.offerLast(frame.clone());
    }

    public synchronized byte[] poll() {
        return frames.pollFirst();
    }

    public synchronized void clear() {
        frames.clear();
    }

    public synchronized int size() {
        return frames.size();
    }

    public synchronized long droppedFrames() {
        return droppedFrames;
    }
}
