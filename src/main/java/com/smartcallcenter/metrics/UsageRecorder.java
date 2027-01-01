package com.smartcallcenter.metrics;

import com.smartcallcenter.integration.TraceContext;
import org.springframework.stereotype.Component;

/** Appends metric events without pricing semantics, sharing trace_id with third-party logs. */
@Component
public class UsageRecorder {

    public static final String CALL_SECONDS = "CALL_SECONDS";
    public static final String CALL_COUNT = "CALL_COUNT";
    public static final String LLM_TOKENS = "LLM_TOKENS";
    public static final String TTS_CHARS = "TTS_CHARS";
    public static final String ASR_SECONDS = "ASR_SECONDS";
    public static final String PEAK_CONCURRENCY = "PEAK_CONCURRENCY";
    public static final String RETRIEVAL_MS = "RETRIEVAL_MS";
    public static final String BARGE_IN = "BARGE_IN";
    public static final String FALLBACK = "FALLBACK";
    public static final String TOOL_CALL = "TOOL_CALL";
    public static final String RAG_HIT = "RAG_HIT";

    private final UsageEventMapper mapper;

    public UsageRecorder(UsageEventMapper mapper) {
        this.mapper = mapper;
    }

    public void record(String callId, String metric, double value, String unit, String traceId) {
        UsageEvent event = new UsageEvent();
        event.setCallId(callId);
        event.setMetric(metric);
        event.setMetricValue(value);
        event.setUnit(unit);
        event.setTraceId(traceId == null || traceId.isBlank() ? TraceContext.current() : traceId);
        event.setOccurredAt(java.time.LocalDateTime.now());
        mapper.insert(event);
    }

    public void record(String callId, String metric, double value, String unit) {
        record(callId, metric, value, unit, null);
    }
}
