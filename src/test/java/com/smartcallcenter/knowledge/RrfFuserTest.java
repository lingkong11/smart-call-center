package com.smartcallcenter.knowledge;

import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RrfFuserTest {

    private final RrfFuser fuser = new RrfFuser();

    @Test
    void fusedScoreUsesK60AndTiesBreakByChunkIdAscending() {
        List<Hit> pg = List.of(hit("c1"), hit("c2"), hit("c3"));
        List<Hit> es = List.of(hit("c2"), hit("c1"));

        List<Hit> hits = fuser.fuse(pg, es, 3);

        assertEquals(3, hits.size());
        assertEquals("c1", hits.get(0).chunkId());
        assertEquals("c2", hits.get(1).chunkId());
        assertEquals("c3", hits.get(2).chunkId());
        assertEquals("PG+ES", hits.get(0).source());
        assertEquals("PG", hits.get(2).source());
        assertEquals(1.0 / 61 + 1.0 / 62, hits.get(0).score(), 1e-9);
        assertEquals(1.0 / 63, hits.get(2).score(), 1e-9);
    }

    @Test
    void topKTruncatesAndEmptyArmsAreAllowed() {
        List<Hit> pg = List.of(hit("a"), hit("b"), hit("c"));
        List<Hit> es = List.of(hit("d"));

        List<Hit> top2 = fuser.fuse(pg, es, 2);
        assertEquals(2, top2.size());
        assertEquals("a", top2.get(0).chunkId());
        assertEquals("d", top2.get(1).chunkId());
        assertTrue(fuser.fuse(List.of(), List.of(), 4).isEmpty());
        assertEquals("ES", fuser.fuse(null, es, 4).get(0).source());
    }

    private static Hit hit(String chunkId) {
        return new Hit(chunkId, "doc-1", "内容-" + chunkId, 0.5, "PG", Map.of());
    }
}
