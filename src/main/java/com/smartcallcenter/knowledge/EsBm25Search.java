package com.smartcallcenter.knowledge;

import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Elasticsearch BM25 keyword recall over the derived IK index. */
@Component
public class EsBm25Search {

    private final EsIndexClient esIndexClient;
    private final ObjectMapper objectMapper;

    public EsBm25Search(EsIndexClient esIndexClient, ObjectMapper objectMapper) {
        this.esIndexClient = esIndexClient;
        this.objectMapper = objectMapper;
    }

    public List<Hit> search(String queryText, int size, long tenantId) throws Exception {
        String json = esIndexClient.query(queryText, size, tenantId);
        JsonNode root = objectMapper.readTree(json);
        if (root.path("error").isObject() || root.path("error").isString()) {
            throw new IllegalStateException("elasticsearch search error");
        }
        List<Hit> hits = new ArrayList<>();
        for (JsonNode item : root.path("hits").path("hits")) {
            JsonNode source = item.path("_source");
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("indexVersion", source.path("index_version").asText("v1"));
            metadata.put("docKey", source.path("doc_key").asText(""));
            hits.add(new Hit(
                    source.path("chunk_id").asText(item.path("_id").asText()),
                    source.path("doc_id").asText(),
                    source.path("content").asText(),
                    item.path("_score").asDouble(),
                    "ES",
                    metadata));
        }
        return hits;
    }
}
