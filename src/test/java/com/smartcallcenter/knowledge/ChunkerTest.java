package com.smartcallcenter.knowledge;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkerTest {

    @Test
    void blankInputProducesNoChunks() {
        assertTrue(Chunker.split(null).isEmpty());
        assertTrue(Chunker.split("   \n\r\n  ").isEmpty());
    }

    @Test
    void shortTextRemainsOneChunk() {
        List<Chunker.Chunk> chunks = Chunker.split("退货政策：签收后七日内可申请退货。");
        assertEquals(1, chunks.size());
        assertEquals(0, chunks.get(0).index());
        assertEquals("退货政策：签收后七日内可申请退货。", chunks.get(0).content());
    }

    @Test
    void longTextSplitsAlongParagraphsWithOverlapAndSequentialIndexes() {
        String paragraph = "产品说明段落，包含售后与配送细则。";
        String text = (paragraph + "\n\n").repeat(250);
        List<Chunker.Chunk> chunks = Chunker.split(text.replace("\r\n", "\n").trim());

        assertTrue(chunks.size() >= 3, "expected multiple chunks, got " + chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            assertEquals(i, chunks.get(i).index());
            assertTrue(chunks.get(i).content().length() <= Chunker.TARGET_CHARS);
        }
        String first = chunks.get(0).content();
        assertTrue(chunks.get(1).content().contains(first.substring(first.length() - 100)));
    }
}
