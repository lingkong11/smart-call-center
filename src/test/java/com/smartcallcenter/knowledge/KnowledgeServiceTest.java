package com.smartcallcenter.knowledge;

import com.smartcallcenter.integration.ThirdPartyInvoker;
import com.smartcallcenter.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class KnowledgeServiceTest {

    @LocalServerPort
    private int port;

    @Autowired
    private KnowledgeService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EmbeddingClient embeddingClient;

    @Autowired
    private EsIndexClient esIndexClient;

    @TestConfiguration
    static class StubExternalClients {
        @Bean
        @Primary
        EmbeddingClient embeddingClientMock() {
            return mock(EmbeddingClient.class);
        }

        @Bean
        @Primary
        EsIndexClient esIndexClientMock() {
            return mock(EsIndexClient.class);
        }
    }

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void stubExternalClients() throws Exception {
        jdbc.update("DELETE FROM knowledge_chunk");
        jdbc.update("DELETE FROM knowledge_doc");
        reset(embeddingClient, esIndexClient);
        TenantContext.set(1L);
        when(embeddingClient.embed(anyString())).thenAnswer(inv ->
                new EmbeddingClient.EmbeddingResult(EmbeddingClient.zeroVector(1024), true, "EMBEDDING_UNAVAILABLE"));
        doNothing().when(esIndexClient).ensureIndex();
        doNothing().when(esIndexClient).deleteDoc(anyLong(), anyLong());
        doNothing().when(esIndexClient).indexChunk(any(), any(), anyLong());
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void ingestStoresChunksEmbeddingsAndEsSync() throws Exception {
        String content = ("退货与配送说明：签收后七日内可申请退货，运费由平台承担。" + "\n\n").repeat(6);
        KnowledgeService.IngestResult result = service.ingest("policy-doc", "售后政策", content);

        assertFalse(result.duplicate());
        assertEquals(1, result.version());
        assertTrue(result.esSynced());
        assertEquals(Chunker.split(content).size(), result.chunkCount());

        List<KnowledgeChunk> chunks = service.listChunks(result.docId());
        assertEquals(result.chunkCount(), chunks.size());
        assertEquals(1024, chunks.get(0).getEmbedding().split(",").length);
        assertTrue(chunks.get(0).getMetadata().contains("policy-doc"));
        verify(esIndexClient).ensureIndex();
        verify(esIndexClient).indexChunk(any(), any(), eq(1L));
    }

    @Test
    void duplicateDocKeyAndContentIsIdempotentAndNewContentBumpsVersion() {
        String content = "会员权益说明：银卡享 95 折，金卡享 9 折。";
        KnowledgeService.IngestResult first = service.ingest("member-doc", "会员权益", content);
        KnowledgeService.IngestResult repeat = service.ingest("member-doc", "会员权益", content);

        assertTrue(repeat.duplicate());
        assertEquals(first.docId(), repeat.docId());
        assertEquals(first.version(), repeat.version());
        assertEquals(first.chunkCount(), repeat.chunkCount());

        KnowledgeService.IngestResult updated = service.ingest("member-doc", "会员权益", content + " 新增生日礼遇。");
        assertFalse(updated.duplicate());
        assertEquals(2, updated.version());
        assertEquals(1, service.listChunks(first.docId()).size());
        assertEquals(1, service.listChunks(updated.docId()).size());
    }

    @Test
    void esFailureKeepsPgDataAndReindexRepairsDerivedIndex() throws Exception {
        doThrow(new IllegalStateException("ES unavailable")).when(esIndexClient).ensureIndex();
        String content = "发票开具指引：订单完成后可在控制台申请电子发票。";
        KnowledgeService.IngestResult ingested = service.ingest("invoice-doc", "发票指引", content);

        assertFalse(ingested.esSynced());
        assertEquals(false, service.getDoc(ingested.docId()).getEsSynced());
        assertEquals(1, service.listChunks(ingested.docId()).size());

        doNothing().when(esIndexClient).ensureIndex();
        KnowledgeService.ReindexResult repaired = service.reindex(ingested.docId());

        assertTrue(repaired.esSynced());
        assertEquals(ingested.chunkCount(), repaired.chunkCount());
        assertTrue(service.getDoc(ingested.docId()).getEsSynced());
        assertEquals(1, service.reindexAll());
    }

    @Test
    void tenantRowsAreIsolatedAndVersionedApiIsReachable() throws Exception {
        jdbc.update("MERGE INTO tenant (id, code, name, mode, active, created_at) KEY(id) "
                + "VALUES (2, 't2', '租户二', 'saas', TRUE, CURRENT_TIMESTAMP)");
        String content = "租户专属知识条目。";
        KnowledgeService.IngestResult t1 = service.ingest("tenant-doc", "租户一文档", content);

        TenantContext.set(2L);
        try {
            assertNull(service.getDoc(t1.docId()));
            KnowledgeService.IngestResult t2 = service.ingest("tenant-doc", "租户二文档", content);
            assertFalse(t2.duplicate());
            assertEquals(1, t2.version());
            assertEquals(2, jdbc.queryForObject(
                    "SELECT tenant_id FROM knowledge_doc WHERE id = ?", Integer.class, t2.docId()));
        } finally {
            TenantContext.set(1L);
        }

        String body = "{\"docKey\":\"api-doc\",\"title\":\"接口文档\",\"content\":\"API 知识内容。\"}";
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/v1/knowledge/docs"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"chunkCount\":1"), response.body());

        HttpResponse<String> invalid = http.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/v1/knowledge/docs"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"docKey\":\"bad\",\"content\":\"\"}",
                                StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(400, invalid.statusCode(), invalid.body());
        assertNotNull(service.getDoc(t1.docId()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void embeddingClientUsesFixedModelAndLogsViaThirdPartyInvoker() throws Exception {
        StringBuilder vector = new StringBuilder();
        for (int i = 0; i < 1024; i++) {
            if (i > 0) {
                vector.append(',');
            }
            vector.append("0.01");
        }
        String json = "{\"data\":[{\"embedding\":[" + vector + "]}]}";
        ThirdPartyInvoker invoker = mock(ThirdPartyInvoker.class);
        when(invoker.invoke(eq("bailian"), eq("embeddings"), anyString(), anyString(),
                ArgumentMatchers.<Callable<String>>any())).thenReturn(json);
        KnowledgeProperties props = new KnowledgeProperties();
        props.getEmbedding().setApiKey("test-key");

        EmbeddingClient client = new EmbeddingClient(props, invoker, new ObjectMapper());
        EmbeddingClient.EmbeddingResult result = client.embed("样例文本");

        assertFalse(result.degraded());
        assertEquals("NONE", result.reason());
        assertEquals(1024, result.literal().split(",").length);
        assertEquals("qwen3.7-text-embedding-flash", props.getEmbedding().getModel());
        verify(invoker).invoke(eq("bailian"), eq("embeddings"), anyString(), anyString(),
                ArgumentMatchers.<Callable<String>>any());
    }
}
