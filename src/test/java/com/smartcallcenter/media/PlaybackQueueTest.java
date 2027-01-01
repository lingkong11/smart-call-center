package com.smartcallcenter.media;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaybackQueueTest {

    @Test
    void dropsOldestFrameOnOverflow() {
        PlaybackQueue queue = new PlaybackQueue(2);
        queue.offer(new byte[]{1});
        queue.offer(new byte[]{2});
        queue.offer(new byte[]{3});
        assertEquals(2, queue.size());
        assertEquals(1, queue.droppedFrames());
        assertArrayEquals(new byte[]{2}, queue.poll());
        assertArrayEquals(new byte[]{3}, queue.poll());
        assertNull(queue.poll());
    }

    @Test
    void clearRemovesAllPendingFrames() {
        PlaybackQueue queue = new PlaybackQueue(10);
        queue.offer(new byte[]{1, 2, 3});
        assertFalseQueueEmpty(queue);
        queue.clear();
        assertEquals(0, queue.size());
        assertNull(queue.poll());
    }

    private static void assertFalseQueueEmpty(PlaybackQueue queue) {
        assertTrue(queue.size() > 0);
    }
}
