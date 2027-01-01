package com.smartcallcenter.ai;

import com.smartcallcenter.ai.core.LlmClient;
import com.smartcallcenter.ai.core.OfflineLlmClient;
import com.smartcallcenter.ai.core.OpenAiLlmClient;
import com.smartcallcenter.ai.tool.ToolRegistry;
import com.smartcallcenter.ai.voice.OfflineAsrClient;
import com.smartcallcenter.ai.voice.OfflineTtsClient;
import com.smartcallcenter.ai.voice.WsAsrClient;
import com.smartcallcenter.ai.voice.WsTtsClient;
import com.smartcallcenter.common.Cancellation;

import com.smartcallcenter.config.ConfigService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiClientFactoryTest {

    @Test
    void emptyCredentialsSelectOfflineImplementations() {
        ConfigService config = mock(ConfigService.class);
        when(config.modelSettings()).thenReturn(Map.of("asr_ws_url", "", "llm_base_url", "",
                "llm_api_key", "", "tts_ws_url", ""));

        AiClientFactory factory = new AiClientFactory(config);

        assertInstanceOf(OfflineAsrClient.class, factory.asr());
        assertInstanceOf(OfflineLlmClient.class, factory.llm());
        assertInstanceOf(OfflineTtsClient.class, factory.tts());
    }

    @Test
    void configuredEndpointsSelectOnlineImplementations() {
        ConfigService config = mock(ConfigService.class);
        when(config.modelSettings()).thenReturn(Map.of("asr_ws_url", "ws://127.0.0.1:9001/asr",
                "llm_base_url", "http://127.0.0.1:9002/v1", "llm_api_key", "sk-test",
                "tts_ws_url", "ws://127.0.0.1:9003/tts"));

        AiClientFactory factory = new AiClientFactory(config);

        assertInstanceOf(WsAsrClient.class, factory.asr());
        assertInstanceOf(OpenAiLlmClient.class, factory.llm());
        assertInstanceOf(WsTtsClient.class, factory.tts());
    }

    @Test
    void openAiClientParsesSseToolCallAndText() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String[] body = new String[] { "" };
        server.createContext("/v1/chat/completions", exchange -> {
            body[0] = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] response = ("data: {\"choices\":[{\"delta\":{\"content\":\"正在查询\"}}]}\n\n"
                    + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"function\":{\"name\":\"query_order\","
                    + "\"arguments\":\"{\\\"key\\\":\\\"1001\\\"}\"}}]}}]}\n\n"
                    + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            Map<String, String> settings = new LinkedHashMap<>();
            settings.put("llm_base_url", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            settings.put("llm_api_key", "sk-test");
            settings.put("llm_model", "qwen-plus");
            ConfigService config = mock(ConfigService.class);
            when(config.modelSettings()).thenReturn(settings);

            LlmClient client = new AiClientFactory(config).llm();
            LlmClient.Reply reply = client.complete(
                    List.of(new LlmClient.Message("user", "查订单 1001")), ToolRegistry.QUERY_ORDER_ONLY,
                    new Cancellation());

            assertEquals("query_order", reply.toolName());
            assertTrue(reply.toolArgs().contains("1001"), reply.toolArgs());
            assertTrue(body[0].contains("\"stream\":true"), body[0]);
            assertTrue(body[0].contains("query_order"), body[0]);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void openAiClientParsesTextSseAndPropagatesHttpErrors() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] response;
            if (exchange.getRequestHeaders().getFirst("Authorization").contains("bad")) {
                response = "unauthorized".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(401, response.length);
            } else {
                response = ("data: {\"choices\":[{\"delta\":{\"content\":\"您好\"}}]}\n\n"
                        + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, response.length);
            }
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            LlmClient ok = new OpenAiLlmClient(base, "good", "qwen-plus", new ObjectMapper());
            LlmClient.Reply reply = ok.complete(List.of(new LlmClient.Message("user", "你好")),
                    Map.of(), new Cancellation());
            assertEquals("您好", reply.text());
            assertEquals(null, reply.toolName());
            assertThrows(IllegalStateException.class,
                    () -> new OpenAiLlmClient(base, "bad", "qwen-plus", new ObjectMapper())
                            .complete(List.of(new LlmClient.Message("user", "你好")), Map.of(), new Cancellation()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void cancelledLlmRequestAndExistingEndpointAreHandled() {
        Cancellation cancelled = new Cancellation();
        cancelled.cancel();
        OpenAiLlmClient client = new OpenAiLlmClient("http://127.0.0.1:1/v1/chat/completions",
                "sk-test", "qwen-plus", new ObjectMapper());
        assertThrows(IllegalStateException.class,
                () -> client.complete(List.of(new LlmClient.Message("user", "你好")), Map.of(), cancelled));
    }

    @Test
    void factoryRefreshesWhenConfigurationChanges() {
        ConfigService config = mock(ConfigService.class);
        when(config.modelSettings()).thenReturn(Map.of("llm_api_key", ""));
        AiClientFactory factory = new AiClientFactory(config);
        assertInstanceOf(OfflineLlmClient.class, factory.llm());

        when(config.modelSettings()).thenReturn(Map.of("llm_base_url", "http://127.0.0.1:9002/v1",
                "llm_api_key", "sk-test"));
        assertInstanceOf(OpenAiLlmClient.class, factory.llm());
    }
}
