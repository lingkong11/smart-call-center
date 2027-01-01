package com.smartcallcenter.web;

import com.smartcallcenter.integration.ThirdPartyCallLog;
import com.smartcallcenter.integration.ThirdPartyCallLogMapper;
import com.smartcallcenter.metrics.CallInsight;
import com.smartcallcenter.metrics.CallInsightMapper;
import com.smartcallcenter.metrics.CallMetrics;
import com.smartcallcenter.metrics.CallMetricsMapper;
import com.smartcallcenter.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ConsoleApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ThirdPartyCallLogMapper thirdPartyMapper;

    @Autowired
    private CallMetricsMapper metricsMapper;

    @Autowired
    private CallInsightMapper insightMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM third_party_call_log");
        jdbc.update("DELETE FROM call_insight");
        jdbc.update("DELETE FROM call_metrics");
        jdbc.update("MERGE INTO tenant (id, code, name, mode, active, created_at) KEY(id) "
                + "VALUES (2, 't2', '租户二', 'saas', TRUE, CURRENT_TIMESTAMP)");
        TenantContext.set(1L);

        ThirdPartyCallLog ok = new ThirdPartyCallLog();
        ok.setCallId("console-call-1");
        ok.setTraceId("trace-console");
        ok.setProvider("bailian");
        ok.setApi("embeddings");
        ok.setEndpointMasked("https://dashscope.example.com/v1/embeddings");
        ok.setRequestDigest("len=20,sha=abcdef");
        ok.setStatus("SUCCESS");
        ok.setLatencyMs(18);
        ok.setErrorMessageMasked("contact 13812345678 Authorization Bearer sk-supersecret");
        ok.setOccurredAt(LocalDateTime.now());
        thirdPartyMapper.insert(ok);

        ThirdPartyCallLog slow = new ThirdPartyCallLog();
        slow.setCallId("console-call-2");
        slow.setTraceId("trace-console-2");
        slow.setProvider("elasticsearch");
        slow.setApi("search");
        slow.setEndpointMasked("http://elasticsearch:9200/knowledge_chunk_v1/_search");
        slow.setStatus("ERROR");
        slow.setLatencyMs(320);
        slow.setErrorCode("ES_TIMEOUT");
        slow.setOccurredAt(LocalDateTime.now());
        thirdPartyMapper.insert(slow);

        CallMetrics metrics = new CallMetrics();
        metrics.setCallId("console-call-1");
        metrics.setDirection("inbound");
        metrics.setEndReason("NORMAL_CLEARING");
        metrics.setRingMs(1000);
        metrics.setTalkMs(9000);
        metrics.setTotalMs(10000);
        metrics.setRagHitCount(2);
        metrics.setToolCallCount(1);
        metrics.setCreatedAt(LocalDateTime.now());
        metricsMapper.insert(metrics);

        CallInsight insight = new CallInsight();
        insight.setCallId("console-call-1");
        insight.setSummary("共 2 轮对话，用户关注：订单 20260001");
        insight.setIntentTags("ORDER_QUERY");
        insight.setSentimentTag("NEUTRAL");
        insight.setLeadGrade("HIGH");
        insight.setGoalAchieved(true);
        insight.setQaAdvice("话术完整");
        insight.setTraceId("trace-console");
        insight.setCreatedAt(LocalDateTime.now());
        insightMapper.insert(insight);
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void thirdPartyFilterAndCsvExportMatchDatabaseAndMaskSensitiveData() throws Exception {
        HttpResponse<String> filtered = get("/api/v1/telemetry/third-party?provider=bailian&status=SUCCESS&minLatencyMs=10");
        assertEquals(200, filtered.statusCode(), filtered.body());
        assertTrue(filtered.body().contains("\"callId\":\"console-call-1\""), filtered.body());
        assertFalse(filtered.body().contains("console-call-2"), filtered.body());

        HttpResponse<String> csv = get("/api/v1/telemetry/third-party/export.csv?provider=bailian&status=SUCCESS");
        assertEquals(200, csv.statusCode(), csv.body());
        assertTrue(csv.body().startsWith("\uFEFFcall_id,trace_id,provider"), "missing UTF-8 BOM");
        assertTrue(csv.body().contains("138****5678"), csv.body());
        assertFalse(csv.body().contains("13812345678"), "raw phone leaked");
        assertFalse(csv.body().contains("sk-supersecret"), "secret leaked");
        assertEquals(2, csv.body().lines().count(), "header + one filtered row expected");
    }

    @Test
    void tenantMismatchIsRejectedAndOtherTenantRowsAreInvisible() throws Exception {
        HttpResponse<String> forbidden = get("/api/v1/telemetry/third-party?tenantId=2");
        assertEquals(403, forbidden.statusCode(), forbidden.body());
        assertTrue(forbidden.body().contains("TENANT_MISMATCH"), forbidden.body());

        TenantContext.set(2L);
        try {
            assertEquals(0, thirdPartyMapper.selectList(null).stream()
                    .filter(row -> "console-call-1".equals(row.getCallId())).count());
            assertEquals(1, jdbc.queryForObject(
                    "SELECT tenant_id FROM third_party_call_log WHERE call_id = 'console-call-1'",
                    Integer.class));
        } finally {
            TenantContext.set(1L);
        }
    }

    @Test
    void metricsInsightAndCsvExportShareTraceId() throws Exception {
        HttpResponse<String> metrics = get("/api/v1/telemetry/calls/console-call-1/metrics");
        assertEquals(200, metrics.statusCode(), metrics.body());
        assertTrue(metrics.body().contains("\"ragHitCount\":2"), metrics.body());

        HttpResponse<String> insight = get("/api/v1/telemetry/calls/console-call-1/insight");
        assertEquals(200, insight.statusCode(), insight.body());
        assertTrue(insight.body().contains("\"leadGrade\":\"HIGH\""), insight.body());
        assertTrue(metrics.body().contains("\"callId\":\"console-call-1\""));
        assertTrue(insight.body().contains("\"traceId\":\"trace-console\""));

        HttpResponse<String> csv = get("/api/v1/telemetry/calls/export.csv");
        assertEquals(200, csv.statusCode(), csv.body());
        assertTrue(csv.body().startsWith("\uFEFFcall_id,direction"), "missing UTF-8 BOM");
        assertTrue(csv.body().contains(",ORDER_QUERY,NEUTRAL,HIGH,true,话术完整,trace-console"), csv.body());
        assertEquals(2, csv.body().lines().count());
    }

    @Test
    void consolePageExposesKnowledgeRetrievalAndExportActions() throws Exception {
        HttpResponse<String> page = get("/");
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("上传入库"), page.body());
        assertTrue(page.body().contains("执行混合检索"), page.body());
        assertTrue(page.body().contains("导出日志 CSV"), page.body());
        assertTrue(page.body().contains("PostgreSQL"), page.body());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
