package com.smartcallcenter.knowledge;

import com.smartcallcenter.integration.ThirdPartyInvoker;
import com.smartcallcenter.integration.TraceContext;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Derived BM25 index client; PostgreSQL remains the source of truth. */
@Component
public class EsIndexClient {

    /** Index management and writes are not part of the real-time 250 ms retrieval deadline. */
    private static final int ADMIN_TIMEOUT_MS = 5000;

    private final KnowledgeProperties properties;
    private final ThirdPartyInvoker invoker;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(1000)).build();

    public EsIndexClient(KnowledgeProperties properties, ThirdPartyInvoker invoker, ObjectMapper objectMapper) {
        this.properties = properties;
        this.invoker = invoker;
        this.objectMapper = objectMapper;
    }

    /** Creates the single-shard, zero-replica IK index once; safe to call on every ingest. */
    public void ensureIndex() throws Exception {
        KnowledgeProperties.Es cfg = properties.getEs();
        String endpoint = cfg.getUrl() + "/" + cfg.getIndex();
        boolean exists = invoker.invoke("elasticsearch", "index_exists", endpoint, "",
                () -> status("HEAD", endpoint, "", ADMIN_TIMEOUT_MS) == 200);
        if (exists) {
            return;
        }
        Map<String, Object> mapping = Map.of(
                "settings", Map.of("number_of_shards", 1, "number_of_replicas", 0),
                "mappings", Map.of("properties", Map.of(
                        "tenant_id", Map.of("type", "long"),
                        "chunk_id", Map.of("type", "keyword"),
                        "doc_id", Map.of("type", "long"),
                        "doc_key", Map.of("type", "keyword"),
                        "chunk_index", Map.of("type", "integer"),
                        "content", Map.of("type", "text", "analyzer", "ik_max_word",
                                "search_analyzer", "ik_smart"),
                        "index_version", Map.of("type", "keyword"))));
        String json = objectMapper.writeValueAsString(mapping);
        invoker.invoke("elasticsearch", "create_index", endpoint, json, () -> {
            int code = status("PUT", endpoint, json, ADMIN_TIMEOUT_MS);
            if (code >= 400 && code != 400) {
                throw new IllegalStateException("elasticsearch HTTP " + code);
            }
            return null;
        });
    }

    public void indexChunk(KnowledgeDoc doc, KnowledgeChunk chunk, long tenantId) throws Exception {
        KnowledgeProperties.Es cfg = properties.getEs();
        String docId = "chunk-" + chunk.getId();
        String endpoint = cfg.getUrl() + "/" + cfg.getIndex() + "/_doc/" + docId + "?refresh=true";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenant_id", tenantId);
        body.put("chunk_id", String.valueOf(chunk.getId()));
        body.put("doc_id", doc.getId());
        body.put("doc_key", doc.getDocKey());
        body.put("chunk_index", chunk.getChunkIndex());
        body.put("content", chunk.getContent());
        body.put("index_version", "v" + doc.getVersion());
        String json = objectMapper.writeValueAsString(body);
        invoker.invoke("elasticsearch", "index", endpoint, json, () -> send("PUT", endpoint, json, ADMIN_TIMEOUT_MS));
    }

    public void deleteDoc(long docId, long tenantId) throws Exception {
        KnowledgeProperties.Es cfg = properties.getEs();
        String endpoint = cfg.getUrl() + "/" + cfg.getIndex() + "/_delete_by_query?refresh=true";
        String json = objectMapper.writeValueAsString(Map.of(
                "query", Map.of("bool", Map.of("filter", java.util.List.of(
                        Map.of("term", Map.of("tenant_id", tenantId)),
                        Map.of("term", Map.of("doc_id", docId)))))));
        invoker.invoke("elasticsearch", "delete_by_query", endpoint, json,
                () -> send("POST", endpoint, json, ADMIN_TIMEOUT_MS));
    }

    public String query(String queryText, int size, long tenantId) throws Exception {
        KnowledgeProperties.Es cfg = properties.getEs();
        String endpoint = cfg.getUrl() + "/" + cfg.getIndex() + "/_search";
        String json = objectMapper.writeValueAsString(searchBody(queryText, size, tenantId));
        return invoker.invoke("elasticsearch", "search", endpoint, json,
                () -> send("POST", endpoint, json, cfg.getTimeoutMs()));
    }

    /** Pure query body builder; tenant_id filter is mandatory and never caller-supplied. */
    public static Map<String, Object> searchBody(String queryText, int size, long tenantId) {
        return Map.of(
                "size", size,
                "query", Map.of("bool", Map.of(
                        "filter", java.util.List.of(Map.of("term", Map.of("tenant_id", tenantId))),
                        "must", java.util.List.of(Map.of("match", Map.of("content",
                                Map.of("query", queryText, "analyzer", "ik_smart")))))));
    }

    public String currentTraceId() {
        return TraceContext.current();
    }

    private String send(String method, String endpoint, String body, int timeoutMs) throws Exception {
        HttpResponse<String> response = request(method, endpoint, body, timeoutMs);
        if (response.statusCode() >= 400) {
            throw new IllegalStateException("elasticsearch HTTP " + response.statusCode());
        }
        return response.body();
    }

    private int status(String method, String endpoint, String body, int timeoutMs) throws Exception {
        return request(method, endpoint, body, timeoutMs).statusCode();
    }

    private HttpResponse<String> request(String method, String endpoint, String body, int timeoutMs) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
