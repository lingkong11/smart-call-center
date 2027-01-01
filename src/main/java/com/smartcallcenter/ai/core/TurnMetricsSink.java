package com.smartcallcenter.ai.core;

/** Inverted boundary so the AI core emits usage metrics without depending on persistence. */
public interface TurnMetricsSink {

    void record(String sessionId, String metric, double value, String unit, String traceId);
}
