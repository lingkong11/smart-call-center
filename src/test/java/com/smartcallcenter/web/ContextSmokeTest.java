package com.smartcallcenter.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies Spring Boot 4 wiring, embedded Tomcat WebSocket, MyBatis-Plus and SQL init. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ContextSmokeTest {

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void configAndCallsEndpointsWorkWithInitializedDatabase() throws Exception {
        String config = get("/api/config");
        assertTrue(config.contains("\"greeting\""), config);
        assertTrue(config.contains("\"llm_api_key\""), config);

        String calls = get("/api/calls");
        assertTrue(calls.contains("\"records\""), calls);

        String doctor = get("/api/health/doctor");
        assertTrue(doctor.contains("\"postgres\":\"OK\""), doctor);
        assertTrue(doctor.contains("\"stage\":\"MVP-ready\""), doctor);
        assertTrue(doctor.contains("\"aiMode\":\"offline-fallback\""), doctor);
    }

    @Test
    void secretConfigIsMaskedAfterSave() throws Exception {
        HttpResponse<String> saved = http.send(
                HttpRequest.newBuilder(uri("/api/config"))
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"llm_api_key\":\"sk-test-123\"}", StandardCharsets.UTF_8))
                        .header("Content-Type", "application/json").build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, saved.statusCode(), saved.body());
        assertTrue(get("/api/config").contains("\"llm_api_key\":\"****\""));
    }

    @Test
    void consolePageAndTransferEndpointAreWired() throws Exception {
        String page = get("/");
        assertTrue(page.contains("转人工"), page);
        assertTrue(page.contains("系统配置"), page);
        assertTrue(page.contains("逐轮字幕"), page);

        HttpResponse<String> transfer = http.send(
                HttpRequest.newBuilder(uri("/api/calls/does-not-exist/transfer"))
                        .POST(HttpRequest.BodyPublishers.ofString("{}", StandardCharsets.UTF_8))
                        .header("Content-Type", "application/json").build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(404, transfer.statusCode(), transfer.body());
    }

    @Test
    void configSaveAppliesPromptImmediately() throws Exception {
        HttpResponse<String> saved = http.send(
                HttpRequest.newBuilder(uri("/api/config"))
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"greeting\":\"热更新问候语\"}", StandardCharsets.UTF_8))
                        .header("Content-Type", "application/json").build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, saved.statusCode(), saved.body());
        assertTrue(get("/api/config").contains("\"greeting\":\"热更新问候语\""));
    }

    @Test
    void apiErrorPathsReturnExplicitStatusCodes() throws Exception {
        HttpResponse<String> outbound = http.send(
                HttpRequest.newBuilder(uri("/api/calls/outbound"))
                        .POST(HttpRequest.BodyPublishers.ofString("{\"callee\":\"1001\"}", StandardCharsets.UTF_8))
                        .header("Content-Type", "application/json").build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(503, outbound.statusCode(), outbound.body());

        HttpResponse<String> hangup = http.send(
                HttpRequest.newBuilder(uri("/api/calls/missing-call/hangup"))
                        .POST(HttpRequest.BodyPublishers.ofString("", StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(404, hangup.statusCode(), hangup.body());

        HttpResponse<String> missing = http.send(
                HttpRequest.newBuilder(uri("/api/calls/missing-call")).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(404, missing.statusCode(), missing.body());
        assertEquals("[]", get("/api/calls/missing-call/turns"));
    }

    private String get(String path) throws Exception {
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(uri(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, response.statusCode(), path + " -> " + response.body());
        return response.body();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
