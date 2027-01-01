package com.smartcallcenter.knowledge;

import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import com.smartcallcenter.knowledge.api.RetrievalRequestNormalizer;
import com.smartcallcenter.knowledge.api.TenantMismatchException;
import com.smartcallcenter.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class HybridRetrieverTest {

    @Autowired
    private HybridRetriever retriever;

    @Autowired
    private RetrievalRequestNormalizer normalizer;

    @Autowired
    private EmbeddingClient embeddingClient;

    @Autowired
    private PgVectorSearch pgVectorSearch;

    @Autowired
    private EsBm25Search esBm25Search;

    @TestConfiguration
    static class ArmMocks {
        @Bean
        @Primary
        EmbeddingClient embeddingClientMock() {
            return mock(EmbeddingClient.class);
        }

        @Bean
        @Primary
        PgVectorSearch pgVectorSearchMock() {
            return mock(PgVectorSearch.class);
        }

        @Bean
        @Primary
        EsBm25Search esBm25SearchMock() {
            return mock(EsBm25Search.class);
        }
    }

    @BeforeEach
    void resetArms() {
        reset(embeddingClient, pgVectorSearch, esBm25Search);
        TenantContext.set(1L);
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void bothArmsSucceedAndFuseWithinDeadline() throws Exception {
        when(embeddingClient.embed("退货政策"))
                .thenReturn(new EmbeddingClient.EmbeddingResult(EmbeddingClient.zeroVector(1024), false, "NONE"));
        when(esBm25Search.search("退货政策", 12, 1L))
                .thenReturn(List.of(hit("1", "ES", Map.of("indexVersion", "v2")), hit("2", "ES", Map.of())));
        when(pgVectorSearch.search(EmbeddingClient.zeroVector(1024), 12))
                .thenReturn(List.of(hit("2", "PG", Map.of()), hit("3", "PG", Map.of())));

        RetrievalResponse response = retriever.retrieve(request("退货政策", 4, 250L));

        assertFalse(response.degraded());
        assertEquals("NONE", response.degradeReason());
        assertEquals("v2", response.indexVersion());
        assertEquals(3, response.hits().size());
        assertEquals("PG+ES", response.hits().stream()
                .filter(h -> h.chunkId().equals("2")).findFirst().orElseThrow().source());
        assertTrue(response.latencyMs() <= HybridRetriever.TOTAL_DEADLINE_MS);
        verify(esBm25Search).search("退货政策", 12, 1L);
    }

    @Test
    void embeddingUnavailableUsesEsOnlyAndSkipsPg() throws Exception {
        when(embeddingClient.embed("配送时效"))
                .thenReturn(new EmbeddingClient.EmbeddingResult(EmbeddingClient.zeroVector(1024), true, "EMBEDDING_UNAVAILABLE"));
        when(esBm25Search.search("配送时效", 12, 1L)).thenReturn(List.of(hit("9", "ES", Map.of())));

        RetrievalResponse response = retriever.retrieve(request("配送时效", 4, 250L));

        assertTrue(response.degraded());
        assertEquals("EMBEDDING_UNAVAILABLE", response.degradeReason());
        assertEquals(1, response.hits().size());
        verify(pgVectorSearch, never()).search(anyString(), anyInt());
    }

    @Test
    void esTimeoutReturnsPgHits() throws Exception {
        when(embeddingClient.embed("安装说明"))
                .thenReturn(new EmbeddingClient.EmbeddingResult(EmbeddingClient.zeroVector(1024), false, "NONE"));
        when(esBm25Search.search("安装说明", 12, 1L)).thenAnswer(inv -> {
            Thread.sleep(400L);
            return List.of();
        });
        when(pgVectorSearch.search(EmbeddingClient.zeroVector(1024), 12))
                .thenReturn(List.of(hit("7", "PG", Map.of())));

        RetrievalResponse response = retriever.retrieve(request("安装说明", 4, 250L));

        assertTrue(response.degraded());
        assertEquals("ES_TIMEOUT", response.degradeReason());
        assertEquals(1, response.hits().size());
        assertEquals("7", response.hits().get(0).chunkId());
        assertTrue(response.latencyMs() <= HybridRetriever.TOTAL_DEADLINE_MS);
    }

    @Test
    void pgErrorReturnsEsHitsAndAllFailuresReturnEmpty() throws Exception {
        when(embeddingClient.embed("会员权益"))
                .thenReturn(new EmbeddingClient.EmbeddingResult(EmbeddingClient.zeroVector(1024), false, "NONE"));
        when(esBm25Search.search("会员权益", 12, 1L)).thenReturn(List.of(hit("5", "ES", Map.of())));
        when(pgVectorSearch.search(EmbeddingClient.zeroVector(1024), 12))
                .thenThrow(new IllegalStateException("pg down"));

        RetrievalResponse pgDegraded = retriever.retrieve(request("会员权益", 4, 250L));
        assertTrue(pgDegraded.degraded());
        assertEquals("PG_ERROR", pgDegraded.degradeReason());
        assertEquals("5", pgDegraded.hits().get(0).chunkId());

        when(esBm25Search.search("会员权益", 12, 1L))
                .thenThrow(new IllegalStateException("es down"));
        RetrievalResponse empty = retriever.retrieve(request("会员权益", 4, 250L));
        assertTrue(empty.degraded());
        assertEquals("ALL_ARMS_FAILED", empty.degradeReason());
        assertTrue(empty.hits().isEmpty());
        assertTrue(empty.latencyMs() <= HybridRetriever.TOTAL_DEADLINE_MS);
    }

    @Test
    void bothRecallArmsEnforceTenantFilterAndHnswSettings() throws Exception {
        assertTrue(PgVectorSearch.SQL.contains("c.tenant_id = ?"));
        assertTrue(PgVectorSearch.SQL.contains("embedding <=> ?::vector"));
        assertTrue(PgVectorSearch.SET_EF_SEARCH.contains("hnsw.ef_search = 40"));

        Map<String, Object> esBody = EsIndexClient.searchBody("订单", 12, 7L);
        String serialized = new ObjectMapper().writeValueAsString(esBody);
        assertTrue(serialized.contains("\"tenant_id\":7"), serialized);
        assertTrue(serialized.contains("ik_smart"), serialized);

        assertThrows(TenantMismatchException.class, () -> normalizer.normalize(
                new RetrievalRequest(99L, Channel.IM, "s1", "订单", 4, Map.of(), 250L, "trace")));

        EsIndexClient rawClient = mock(EsIndexClient.class);
        when(rawClient.query("订单", 3, 7L)).thenReturn("""
                {"hits":{"hits":[{"_id":"x","_score":3.2,"_source":{
                  "chunk_id":"42","doc_id":"10","content":"订单说明","tenant_id":7,"index_version":"v3"}}]}}
                """);
        List<Hit> parsed = new EsBm25Search(rawClient, new ObjectMapper()).search("订单", 3, 7L);
        assertEquals("42", parsed.get(0).chunkId());
        assertEquals("v3", parsed.get(0).metadata().get("indexVersion"));
        verify(rawClient).query("订单", 3, 7L);
    }

    private static RetrievalRequest request(String query, int topK, long timeoutMs) {
        return new RetrievalRequest(1L, Channel.VOICE, "call-1", query, topK, Map.of(), timeoutMs, "trace-hybrid");
    }

    private static Hit hit(String chunkId, String source, Map<String, Object> metadata) {
        return new Hit(chunkId, "doc-1", "片段-" + chunkId, 1.0, source, metadata);
    }
}
