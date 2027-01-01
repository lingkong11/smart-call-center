package com.smartcallcenter.knowledge;

import com.smartcallcenter.ai.channel.ImChannelAdapter;
import com.smartcallcenter.ai.channel.VoiceChannelAdapter;
import com.smartcallcenter.knowledge.api.KnowledgeRetriever;
import com.smartcallcenter.knowledge.api.RetrievalContract.Channel;
import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import com.smartcallcenter.knowledge.api.RetrievalRequestNormalizer;
import com.smartcallcenter.knowledge.api.TenantMismatchException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class RetrievalContractTest {

    @LocalServerPort
    private int port;

    @Autowired
    private RetrievalRequestNormalizer normalizer;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void voiceAndImProduceIdenticalHitsUnderOneContract() {
        List<Hit> expected = List.of(new Hit("chunk-1", "doc-1", "退货政策", 0.91, "PG+ES", Map.of()));
        KnowledgeRetriever stub = req -> new RetrievalResponse(expected, false,
                "NONE", 12L, req.traceId(), "v1");
        RetrievalRequest voice = normalizer.normalize(
                VoiceChannelAdapter.fromUtterance("call-1", "退货政策", "trace-1"));
        RetrievalRequest im = normalizer.normalize(new RetrievalRequest(null, Channel.IM,
                "session-1", "退货政策", 4, Map.of(), 250L, "trace-1"));

        RetrievalResponse voiceResponse = stub.retrieve(voice);
        RetrievalResponse imResponse = new ImChannelAdapter(stub, normalizer)
                .retrieve("session-1", "退货政策");

        assertEquals(voiceResponse.hits(), imResponse.hits());
        assertEquals(Channel.VOICE, voice.channel());
        assertEquals(Channel.IM, im.channel());
        assertEquals("退货政策", new ImChannelAdapter(stub, normalizer).reply("session-1", "退货政策"));
    }

    @Test
    void tenantMismatchIsRejectedBeforeRetrieval() {
        RetrievalRequest forged = new RetrievalRequest(99L, Channel.IM, "s1", "问题",
                4, Map.of(), 250L, "trace-2");
        assertThrows(TenantMismatchException.class, () -> normalizer.normalize(forged));
    }

    @Test
    void versionedRestEndpointsReturnContractFields() throws Exception {
        String body = "{\"tenantId\":1,\"channel\":\"IM\",\"sessionId\":\"s1\",\"query\":\"订单\",\"topK\":4,\"timeoutMs\":250,\"traceId\":\"t-rest\"}";
        HttpResponse<String> retrieval = http.send(HttpRequest.newBuilder(uri("/api/v1/retrieval"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, retrieval.statusCode(), retrieval.body());
        assertTrue(retrieval.body().contains("\"degraded\":true"), retrieval.body());
        assertTrue(retrieval.body().contains("\"indexVersion\""), retrieval.body());
        assertTrue(retrieval.body().contains("\"hits\":[]"), retrieval.body());

        HttpResponse<String> chat = http.send(HttpRequest.newBuilder(uri("/api/v1/im/chat"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"sessionId\":\"s1\",\"message\":\"你好\"}",
                        StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, chat.statusCode(), chat.body());
        assertTrue(chat.body().contains("\"reply\""), chat.body());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
