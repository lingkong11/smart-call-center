package com.smartcallcenter.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smartcallcenter.integration.Sanitizer;
import com.smartcallcenter.integration.ThirdPartyCallLog;
import com.smartcallcenter.integration.ThirdPartyCallLogMapper;
import com.smartcallcenter.knowledge.api.TenantMismatchException;
import com.smartcallcenter.metrics.CallInsight;
import com.smartcallcenter.metrics.CallInsightMapper;
import com.smartcallcenter.metrics.CallMetrics;
import com.smartcallcenter.metrics.CallMetricsMapper;
import com.smartcallcenter.security.TenantContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Telemetry queries and sanitized CSV exports for the operations UI. */
@RestController
@RequestMapping("/api/v1/telemetry")
public class TelemetryController {

    private final ThirdPartyCallLogMapper thirdPartyMapper;
    private final CallMetricsMapper metricsMapper;
    private final CallInsightMapper insightMapper;

    public TelemetryController(ThirdPartyCallLogMapper thirdPartyMapper,
                               CallMetricsMapper metricsMapper, CallInsightMapper insightMapper) {
        this.thirdPartyMapper = thirdPartyMapper;
        this.metricsMapper = metricsMapper;
        this.insightMapper = insightMapper;
    }

    @GetMapping("/third-party")
    public List<ThirdPartyCallLog> thirdParty(
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int minLatencyMs,
            @RequestParam(defaultValue = "100") int limit) {
        verifyTenant(tenantId);
        return queryThirdParty(provider, status, minLatencyMs, limit);
    }

    @GetMapping("/calls/{callId}/metrics")
    public ResponseEntity<?> metrics(@PathVariable String callId) {
        CallMetrics metrics = metricsMapper.selectById(callId);
        return metrics == null ? ResponseEntity.status(404).body(Map.of("error", "NOT_FOUND"))
                : ResponseEntity.ok(metrics);
    }

    @GetMapping("/calls/{callId}/insight")
    public ResponseEntity<?> insight(@PathVariable String callId) {
        CallInsight insight = insightMapper.selectById(callId);
        return insight == null ? ResponseEntity.status(404).body(Map.of("error", "NOT_FOUND"))
                : ResponseEntity.ok(insight);
    }

    @GetMapping("/third-party/export.csv")
    public ResponseEntity<byte[]> exportThirdParty(
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int minLatencyMs,
            @RequestParam(defaultValue = "200") int limit) {
        verifyTenant(tenantId);
        List<ThirdPartyCallLog> rows = queryThirdParty(provider, status, minLatencyMs, limit);
        StringBuilder csv = new StringBuilder("call_id,trace_id,provider,api,endpoint_masked,status,error_code,latency_ms,error_message_masked\n");
        for (ThirdPartyCallLog row : rows) {
            csv.append(cell(row.getCallId())).append(',')
                    .append(cell(row.getTraceId())).append(',')
                    .append(cell(row.getProvider())).append(',')
                    .append(cell(row.getApi())).append(',')
                    .append(cell(row.getEndpointMasked())).append(',')
                    .append(cell(row.getStatus())).append(',')
                    .append(cell(row.getErrorCode())).append(',')
                    .append(row.getLatencyMs() == null ? 0 : row.getLatencyMs()).append(',')
                    .append(cell(row.getErrorMessageMasked())).append('\n');
        }
        return csvResponse("third-party-calls.csv", csv.toString());
    }

    @GetMapping("/calls/export.csv")
    public ResponseEntity<byte[]> exportCalls() {
        List<CallMetrics> rows = metricsMapper.selectList(null);
        StringBuilder csv = new StringBuilder("call_id,direction,end_reason,ring_ms,talk_ms,total_ms,first_response_ms,"
                + "transfer_count,barge_in_count,fallback_count,tool_call_count,rag_hit_count,"
                + "intent_tags,sentiment_tag,lead_grade,goal_achieved,qa_advice,trace_id\n");
        for (CallMetrics metrics : rows) {
            CallInsight insight = insightMapper.selectById(metrics.getCallId());
            csv.append(cell(metrics.getCallId())).append(',')
                    .append(cell(metrics.getDirection())).append(',')
                    .append(cell(metrics.getEndReason())).append(',')
                    .append(nz(metrics.getRingMs())).append(',')
                    .append(nz(metrics.getTalkMs())).append(',')
                    .append(nz(metrics.getTotalMs())).append(',')
                    .append(nz(metrics.getFirstResponseMs())).append(',')
                    .append(nz(metrics.getTransferCount())).append(',')
                    .append(nz(metrics.getBargeInCount())).append(',')
                    .append(nz(metrics.getFallbackCount())).append(',')
                    .append(nz(metrics.getToolCallCount())).append(',')
                    .append(nz(metrics.getRagHitCount())).append(',')
                    .append(cell(insight == null ? null : insight.getIntentTags())).append(',')
                    .append(cell(insight == null ? null : insight.getSentimentTag())).append(',')
                    .append(cell(insight == null ? null : insight.getLeadGrade())).append(',')
                    .append(insight != null && Boolean.TRUE.equals(insight.getGoalAchieved())).append(',')
                    .append(cell(insight == null ? null : insight.getQaAdvice())).append(',')
                    .append(cell(insight == null ? null : insight.getTraceId())).append('\n');
        }
        return csvResponse("call-metrics.csv", csv.toString());
    }

    private List<ThirdPartyCallLog> queryThirdParty(String provider, String status,
                                                    int minLatencyMs, int limit) {
        int size = Math.min(200, Math.max(1, limit));
        return thirdPartyMapper.selectList(new LambdaQueryWrapper<ThirdPartyCallLog>()
                .eq(provider != null && !provider.isBlank(), ThirdPartyCallLog::getProvider, provider)
                .eq(status != null && !status.isBlank(), ThirdPartyCallLog::getStatus, status)
                .ge(minLatencyMs > 0, ThirdPartyCallLog::getLatencyMs, minLatencyMs)
                .orderByDesc(ThirdPartyCallLog::getOccurredAt)
                .last("LIMIT " + size));
    }

    private static void verifyTenant(Long tenantId) {
        if (tenantId != null && tenantId != TenantContext.get()) {
            throw new TenantMismatchException("tenant_id does not match authenticated context");
        }
    }

    private static ResponseEntity<byte[]> csvResponse(String filename, String csv) {
        byte[] body = ("\uFEFF" + csv).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }

    private static String cell(String value) {
        String sanitized = Sanitizer.maskText(value == null ? "" : value);
        if (sanitized.contains(",") || sanitized.contains("\"") || sanitized.contains("\n")) {
            return "\"" + sanitized.replace("\"", "\"\"") + "\"";
        }
        return sanitized;
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }
}
