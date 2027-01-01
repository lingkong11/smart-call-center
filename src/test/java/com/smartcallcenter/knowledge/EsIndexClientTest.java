package com.smartcallcenter.knowledge;

import com.smartcallcenter.integration.ThirdPartyInvoker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EsIndexClientTest {

    @Mock
    private ThirdPartyInvoker invoker;

    private EsIndexClient client;

    @BeforeEach
    void setUp() {
        KnowledgeProperties properties = new KnowledgeProperties();
        client = new EsIndexClient(properties, invoker, new ObjectMapper());
    }

    @AfterEach
    void clean() {
        com.smartcallcenter.integration.TraceContext.clear();
    }

    @Test
    void searchBodyAlwaysFiltersByTenantAndUsesIkSmart() {
        Map<String, Object> body = EsIndexClient.searchBody("退货政策", 12, 42L);
        assertEquals(12, body.get("size"));
        Map<?, ?> bool = (Map<?, ?>) ((Map<?, ?>) body.get("query")).get("bool");
        assertEquals(List.of(Map.of("term", Map.of("tenant_id", 42L))), bool.get("filter"));
        Map<?, ?> match = (Map<?, ?>) ((List<?>) bool.get("must")).get(0);
        Map<?, ?> content = (Map<?, ?>) ((Map<?, ?>) match.get("match")).get("content");
        assertEquals("退货政策", content.get("query"));
        assertEquals("ik_smart", content.get("analyzer"));
    }

    @Test
    void ensureIndexCreatesIkMappingOnlyWhenMissing() throws Exception {
        AtomicReference<String> createBody = new AtomicReference<>();
        when(invoker.invoke(eq("elasticsearch"), anyString(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    String api = invocation.getArgument(1);
                    if ("index_exists".equals(api)) {
                        return false;
                    }
                    if ("create_index".equals(api)) {
                        createBody.set(invocation.getArgument(3));
                        return null;
                    }
                    throw new AssertionError("unexpected api " + api);
                });

        client.ensureIndex();

        String body = createBody.get();
        assertTrue(body.contains("ik_max_word"));
        assertTrue(body.contains("ik_smart"));
        assertTrue(body.contains("\"number_of_shards\":1"));
        verify(invoker).invoke(eq("elasticsearch"), eq("index_exists"), anyString(), eq(""), any());
        verify(invoker).invoke(eq("elasticsearch"), eq("create_index"), anyString(), anyString(), any());
    }

    @Test
    void indexDeleteAndQueryEmitTenantScopedRequests() throws Exception {
        AtomicReference<String> indexBody = new AtomicReference<>();
        AtomicReference<String> deleteBody = new AtomicReference<>();
        AtomicReference<String> queryBody = new AtomicReference<>();
        when(invoker.invoke(eq("elasticsearch"), anyString(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    String api = invocation.getArgument(1);
                    switch (api) {
                        case "index" -> indexBody.set(invocation.getArgument(3));
                        case "delete_by_query" -> deleteBody.set(invocation.getArgument(3));
                        case "search" -> queryBody.set(invocation.getArgument(3));
                        default -> throw new AssertionError("unexpected api " + api);
                    }
                    return "{}";
                });

        KnowledgeDoc doc = new KnowledgeDoc();
        doc.setId(3L);
        doc.setDocKey("policy");
        doc.setVersion(2);
        KnowledgeChunk chunk = new KnowledgeChunk();
        chunk.setId(17L);
        chunk.setChunkIndex(0);
        chunk.setContent("七天无理由退换");

        client.indexChunk(doc, chunk, 5L);
        client.deleteDoc(3L, 5L);
        client.query("退换", 6, 5L);

        assertTrue(indexBody.get().contains("\"tenant_id\":5"));
        assertTrue(indexBody.get().contains("\"chunk_id\":\"17\""));
        assertTrue(deleteBody.get().contains("\"doc_id\":3"));
        assertTrue(queryBody.get().contains("\"tenant_id\":5"));
        assertEquals(32, client.currentTraceId().length());
    }
}
