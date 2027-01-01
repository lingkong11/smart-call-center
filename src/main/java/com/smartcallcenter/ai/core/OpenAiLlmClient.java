package com.smartcallcenter.ai.core;

import com.smartcallcenter.common.Cancellation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** OpenAI-compatible SSE chat client with function calling. */
public class OpenAiLlmClient implements LlmClient {

    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public OpenAiLlmClient(String baseUrl, String apiKey, String model, ObjectMapper objectMapper) {
        String trimmed = baseUrl.trim();
        this.endpoint = trimmed.endsWith("/chat/completions") ? trimmed : trimmed.replaceAll("/+$", "") + "/chat/completions";
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "qwen-plus" : model.trim();
        this.objectMapper = objectMapper;
    }

    @Override
    public Reply complete(List<Message> messages, Map<String, ToolSpec> tools, Cancellation cancellation) {
        cancellation.throwIfCancelled();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("stream", true);
        List<Map<String, String>> wireMessages = new ArrayList<>();
        for (Message message : messages) {
            wireMessages.add(Map.of("role", message.role(), "content",
                    message.content() == null ? "" : message.content()));
        }
        body.put("messages", wireMessages);
        if (tools != null && !tools.isEmpty()) {
            List<Map<String, Object>> specs = new ArrayList<>();
            for (ToolSpec spec : tools.values()) {
                specs.add(Map.of("type", "function",
                        "function", Map.of("name", spec.name(), "description", spec.description(),
                                "parameters", spec.parametersJson())));
            }
            body.put("tools", specs);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();
        try {
            HttpResponse<java.util.stream.Stream<String>> response = http.send(request,
                    HttpResponse.BodyHandlers.ofLines());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("LLM HTTP " + response.statusCode());
            }
            StringBuilder text = new StringBuilder();
            StringBuilder toolName = new StringBuilder();
            StringBuilder toolArgs = new StringBuilder();
            try (java.util.stream.Stream<String> lines = response.body()) {
                for (String line : (Iterable<String>) lines::iterator) {
                    cancellation.throwIfCancelled();
                    String trimmed = line.trim();
                    if (!trimmed.startsWith("data:")) {
                        continue;
                    }
                    String payload = trimmed.substring(5).trim();
                    if ("[DONE]".equals(payload)) {
                        break;
                    }
                    JsonNode choice = objectMapper.readTree(payload).path("choices").path(0);
                    JsonNode delta = choice.path("delta");
                    text.append(delta.path("content").asText(""));
                    JsonNode calls = delta.path("tool_calls");
                    if (calls.isArray() && !calls.isEmpty()) {
                        JsonNode function = calls.path(0).path("function");
                        toolName.append(function.path("name").asText(""));
                        toolArgs.append(function.path("arguments").asText(""));
                    }
                }
            }
            return new Reply(text.toString().trim(),
                    toolName.length() == 0 ? null : toolName.toString(),
                    toolArgs.length() == 0 ? null : toolArgs.toString());
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("LLM request failed: " + e.getMessage(), e);
        }
    }
}
