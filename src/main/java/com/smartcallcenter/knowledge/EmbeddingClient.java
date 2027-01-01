package com.smartcallcenter.knowledge;

import com.smartcallcenter.integration.ThirdPartyInvoker;
import com.smartcallcenter.integration.TraceContext;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Calls the OpenAI-compatible embeddings endpoint through the mandatory logging decorator. */
@Component
public class EmbeddingClient {

    public record EmbeddingResult(String literal, boolean degraded, String reason) {
    }

    private final KnowledgeProperties properties;
    private final ThirdPartyInvoker invoker;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(150)).build();

    public EmbeddingClient(KnowledgeProperties properties, ThirdPartyInvoker invoker, ObjectMapper objectMapper) {
        this.properties = properties;
        this.invoker = invoker;
        this.objectMapper = objectMapper;
    }

    public EmbeddingResult embed(String text) {
        KnowledgeProperties.Embedding cfg = properties.getEmbedding();
        if (cfg.getApiKey() == null || cfg.getApiKey().isBlank()) {
            return new EmbeddingResult(zeroVector(cfg.getDimension()), true, "EMBEDDING_UNAVAILABLE");
        }
        String body = objectMapper.writeValueAsString(Map.of(
                "model", cfg.getModel(), "input", List.of(text), "dimensions", cfg.getDimension()));
        try {
            String response = invoker.invoke("bailian", "embeddings", cfg.getEndpoint(), body, () -> {
                HttpRequest request = HttpRequest.newBuilder(URI.create(cfg.getEndpoint()))
                        .timeout(Duration.ofMillis(cfg.getTimeoutMs()))
                        .header("Authorization", "Bearer " + cfg.getApiKey())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                HttpResponse<String> result = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (result.statusCode() >= 400) {
                    throw new IllegalStateException("embedding HTTP " + result.statusCode());
                }
                return result.body();
            });
            return new EmbeddingResult(toLiteral(parseVector(response)), false, "NONE");
        } catch (Exception e) {
            invoker.record("bailian", "embeddings", cfg.getEndpoint(), body,
                    "ERROR", "EMBEDDING_FAILED", e.getMessage(), cfg.getTimeoutMs());
            return new EmbeddingResult(zeroVector(cfg.getDimension()), true, "EMBEDDING_TIMEOUT");
        }
    }

    /** Extracts data[0].embedding from an OpenAI-compatible embeddings response. */
    public static List<Double> parseVector(String json) {
        JsonNode root = new ObjectMapper().readTree(json);
        JsonNode values = root.path("data").path(0).path("embedding");
        List<Double> vector = new ArrayList<>();
        for (JsonNode node : values) {
            vector.add(node.asDouble());
        }
        return vector;
    }

    public static String toLiteral(List<Double> vector) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < vector.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector.get(i));
        }
        return sb.append(']').toString();
    }

    public static String zeroVector(int dimension) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < dimension; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('0');
        }
        return sb.append(']').toString();
    }

    public String currentTraceId() {
        return TraceContext.current();
    }
}
