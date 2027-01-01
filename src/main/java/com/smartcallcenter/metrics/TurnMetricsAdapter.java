package com.smartcallcenter.metrics;

import com.smartcallcenter.ai.core.TurnMetricsSink;
import org.springframework.stereotype.Component;

/** Bridges the channel-neutral AI core to the append-only usage event recorder. */
@Component
public class TurnMetricsAdapter implements TurnMetricsSink {

    private final UsageRecorder recorder;

    public TurnMetricsAdapter(UsageRecorder recorder) {
        this.recorder = recorder;
    }

    @Override
    public void record(String sessionId, String metric, double value, String unit, String traceId) {
        recorder.record(sessionId, metric, value, unit, traceId);
    }
}
