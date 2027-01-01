package com.smartcallcenter.knowledge;

import com.smartcallcenter.knowledge.api.KnowledgeRetriever;
import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import com.smartcallcenter.knowledge.api.RetrievalRequestNormalizer;
import jakarta.annotation.PreDestroy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Channel-neutral hybrid retriever: parallel ES BM25 + pgvector recall fused by RRF within 250 ms. */
@Component
@Primary
public class HybridRetriever implements KnowledgeRetriever {

    public static final long TOTAL_DEADLINE_MS = 250L;
    private static final long PHASE1_BUDGET_MS = 120L;
    private static final long PHASE2_BUDGET_MS = 120L;

    private final RetrievalRequestNormalizer normalizer;
    private final EmbeddingClient embeddingClient;
    private final PgVectorSearch pgVectorSearch;
    private final EsBm25Search esBm25Search;
    private final RrfFuser fuser;
    private final ExecutorService pool = Executors.newFixedThreadPool(8, runnable -> {
        Thread thread = new Thread(runnable, "hybrid-retrieval");
        thread.setDaemon(true);
        return thread;
    });

    public HybridRetriever(RetrievalRequestNormalizer normalizer, EmbeddingClient embeddingClient,
                           PgVectorSearch pgVectorSearch, EsBm25Search esBm25Search, RrfFuser fuser) {
        this.normalizer = normalizer;
        this.embeddingClient = embeddingClient;
        this.pgVectorSearch = pgVectorSearch;
        this.esBm25Search = esBm25Search;
        this.fuser = fuser;
    }

    @PreDestroy
    public void shutdown() {
        pool.shutdownNow();
    }

    @Override
    public RetrievalResponse retrieve(RetrievalRequest raw) {
        RetrievalRequest request = normalizer.normalize(raw);
        long start = System.nanoTime();
        long budget = Math.min(TOTAL_DEADLINE_MS, request.timeoutMs());
        int oversample = request.topK() * 3;
        long tenantId = request.tenantId();

        long phase1Deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.min(PHASE1_BUDGET_MS, budget));
        CompletableFuture<List<Hit>> esFuture = submit(() -> esBm25Search.search(request.query(), oversample, tenantId));
        CompletableFuture<EmbeddingClient.EmbeddingResult> embeddingFuture = submit(() -> embeddingClient.embed(request.query()));
        Outcome<List<Hit>> es = collect(esFuture, phase1Deadline, "ES_TIMEOUT", "ES_ERROR");
        Outcome<EmbeddingClient.EmbeddingResult> embedding =
                collect(embeddingFuture, phase1Deadline, "EMBEDDING_TIMEOUT", "EMBEDDING_UNAVAILABLE");

        List<String> reasons = new ArrayList<>();
        if (es.reason() != null) {
            reasons.add(es.reason());
        }
        if (embedding.reason() != null) {
            reasons.add(embedding.reason());
        }
        if (embedding.value() != null && embedding.value().degraded()) {
            reasons.add(embedding.value().reason());
        }

        List<Hit> pgHits = List.of();
        if (embedding.value() != null && !embedding.value().degraded()) {
            long remaining = Math.min(PHASE2_BUDGET_MS, budget - elapsedMs(start));
            if (remaining > 0) {
                Outcome<List<Hit>> pg = await(
                        () -> pgVectorSearch.search(embedding.value().literal(), oversample),
                        remaining, "PG_TIMEOUT", "PG_ERROR");
                pgHits = pg.value() == null ? List.of() : pg.value();
                if (pg.reason() != null) {
                    reasons.add(pg.reason());
                }
            } else {
                reasons.add("DEADLINE_EXCEEDED");
            }
        }

        List<Hit> esHits = es.value() == null ? List.of() : es.value();
        List<Hit> fused = fuser.fuse(pgHits, esHits, request.topK());
        String degradeReason = resolveDegradeReason(reasons, esHits, pgHits);
        return new RetrievalResponse(fused, !reasons.isEmpty(), degradeReason,
                elapsedMs(start), request.traceId(), indexVersion(esHits));
    }

    private String resolveDegradeReason(List<String> reasons, List<Hit> esHits, List<Hit> pgHits) {
        if (reasons.isEmpty()) {
            return "NONE";
        }
        if (esHits.isEmpty() && pgHits.isEmpty()) {
            return reasons.contains("DEADLINE_EXCEEDED") ? "DEADLINE_EXCEEDED" : "ALL_ARMS_FAILED";
        }
        if (esHits.isEmpty()) {
            return reasons.stream().filter(r -> r.startsWith("ES_")).findFirst().orElse("ES_ERROR");
        }
        return reasons.stream()
                .filter(r -> r.startsWith("EMBEDDING_") || r.startsWith("PG_") || r.equals("DEADLINE_EXCEEDED"))
                .findFirst().orElse("PG_ERROR");
    }

    private String indexVersion(List<Hit> esHits) {
        for (Hit hit : esHits) {
            Object version = hit.metadata() == null ? null : hit.metadata().get("indexVersion");
            if (version != null) {
                return String.valueOf(version);
            }
        }
        return "v1";
    }

    private long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private <T> CompletableFuture<T> submit(Callable<T> action) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return action.call();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, pool);
    }

    private <T> Outcome<T> collect(CompletableFuture<T> future, long deadlineNanos,
                                   String timeoutReason, String errorReason) {
        long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
        if (remainingMs <= 0 && !future.isDone()) {
            future.cancel(true);
            return new Outcome<>(null, timeoutReason);
        }
        try {
            return new Outcome<>(future.get(Math.max(1L, remainingMs), TimeUnit.MILLISECONDS), null);
        } catch (TimeoutException e) {
            future.cancel(true);
            return new Outcome<>(null, timeoutReason);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return new Outcome<>(null, errorReason);
        } catch (Exception e) {
            future.cancel(true);
            return new Outcome<>(null, errorReason);
        }
    }

    private <T> Outcome<T> await(Callable<T> action, long timeoutMs,
                                 String timeoutReason, String errorReason) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        return collect(submit(action), deadline, timeoutReason, errorReason);
    }

    private record Outcome<T>(T value, String reason) {
    }
}
