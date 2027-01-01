package com.smartcallcenter.knowledge;

import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reciprocal Rank Fusion (k=60) with deterministic chunkId tie-breaking. */
@Component
public class RrfFuser {

    public static final int K = 60;

    public List<Hit> fuse(List<Hit> pgHits, List<Hit> esHits, int topK) {
        Map<String, Accumulator> merged = new LinkedHashMap<>();
        accumulate(merged, pgHits, "PG");
        accumulate(merged, esHits, "ES");
        return merged.values().stream()
                .sorted(Comparator.comparingDouble((Accumulator a) -> a.score).reversed()
                        .thenComparing(a -> a.chunkId))
                .limit(Math.max(0, topK))
                .map(Accumulator::toHit)
                .toList();
    }

    private void accumulate(Map<String, Accumulator> merged, List<Hit> armHits, String arm) {
        if (armHits == null) {
            return;
        }
        for (int i = 0; i < armHits.size(); i++) {
            Hit hit = armHits.get(i);
            if (hit == null || hit.chunkId() == null) {
                continue;
            }
            Accumulator acc = merged.computeIfAbsent(hit.chunkId(), id -> new Accumulator(hit));
            acc.score += 1.0 / (K + i + 1);
            acc.arms.add(arm);
        }
    }

    private static final class Accumulator {
        private final String chunkId;
        private final String docId;
        private final String content;
        private final Map<String, Object> metadata;
        private double score;
        private final Set<String> arms = new LinkedHashSet<>();

        private Accumulator(Hit hit) {
            this.chunkId = hit.chunkId();
            this.docId = hit.docId();
            this.content = hit.content();
            this.metadata = hit.metadata() == null ? Map.of() : hit.metadata();
        }

        private Hit toHit() {
            return new Hit(chunkId, docId, content, score, String.join("+", arms), new LinkedHashMap<>(metadata));
        }
    }
}
