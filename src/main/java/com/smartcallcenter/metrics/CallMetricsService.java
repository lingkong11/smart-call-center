package com.smartcallcenter.metrics;

import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/** Aggregates call-level duration and intelligence counters once at hangup. */
@Component
public class CallMetricsService {

    private final CallMetricsMapper metricsMapper;
    private final UsageRecorder recorder;

    public CallMetricsService(CallMetricsMapper metricsMapper, UsageRecorder recorder) {
        this.metricsMapper = metricsMapper;
        this.recorder = recorder;
    }

    public CallMetrics summarize(CallRecord record, List<Turn> turns, String traceId, int ragHitCount) {
        CallMetrics metrics = new CallMetrics();
        metrics.setCallId(record.getId());
        metrics.setDirection(record.getDirection());
        metrics.setEndReason(record.getEndReason());
        metrics.setRingMs(betweenMs(record.getStartedAt(), record.getAnsweredAt()));
        metrics.setTalkMs(betweenMs(record.getAnsweredAt(), record.getEndedAt()));
        metrics.setTotalMs(betweenMs(record.getStartedAt(), record.getEndedAt()));
        metrics.setTransferCount(record.getTransferCount() == null ? 0 : record.getTransferCount());
        metrics.setFirstResponseMs(firstResponseMs(turns));
        metrics.setBargeInCount(count(turns, t -> Boolean.TRUE.equals(t.getBargeIn())));
        metrics.setFallbackCount(count(turns, t -> "FALLBACK".equals(t.getPlaybackStatus())));
        metrics.setToolCallCount(count(turns, t -> "tool".equals(t.getRole())));
        metrics.setRagHitCount(Math.max(0, ragHitCount));
        metrics.setCreatedAt(LocalDateTime.now());

        if (metricsMapper.selectById(record.getId()) == null) {
            metricsMapper.insert(metrics);
        } else {
            metricsMapper.updateById(metrics);
        }
        recorder.record(record.getId(), UsageRecorder.CALL_SECONDS,
                (metrics.getTalkMs() == null ? 0 : metrics.getTalkMs()) / 1000.0, "s", traceId);
        recorder.record(record.getId(), UsageRecorder.CALL_COUNT, 1.0, "call", traceId);
        return metrics;
    }

    public CallMetrics get(String callId) {
        return metricsMapper.selectById(callId);
    }

    private static int firstResponseMs(List<Turn> turns) {
        if (turns == null) {
            return 0;
        }
        int total = 0;
        for (Turn turn : turns) {
            if ("assistant".equals(turn.getRole())) {
                total += nz(turn.getAsrMs()) + nz(turn.getLlmMs()) + nz(turn.getTtsMs());
                if (total > 0) {
                    return total;
                }
            }
        }
        return 0;
    }

    private static int count(List<Turn> turns, java.util.function.Predicate<Turn> predicate) {
        if (turns == null) {
            return 0;
        }
        int count = 0;
        for (Turn turn : turns) {
            if (predicate.test(turn)) {
                count++;
            }
        }
        return count;
    }

    private static Integer betweenMs(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null || to.isBefore(from)) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, Duration.between(from, to).toMillis());
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }
}
