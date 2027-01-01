package com.smartcallcenter.metrics;

import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CallMetricsServiceTest {

    @Autowired
    private CallMetricsService service;

    @Autowired
    private UsageEventMapper usageEvents;

    @Test
    void summarizesDurationsAndIntelligenceCounters() {
        LocalDateTime start = LocalDateTime.now().minusSeconds(12);
        CallRecord call = new CallRecord();
        call.setId("metrics-call-1");
        call.setDirection("outbound");
        call.setStatus("COMPLETED");
        call.setEndReason("NORMAL_CLEARING");
        call.setTransferCount(1);
        call.setStartedAt(start);
        call.setAnsweredAt(start.plusSeconds(2));
        call.setEndedAt(start.plusSeconds(10));

        Turn user = new Turn();
        user.setRole("user");
        user.setBargeIn(true);
        Turn tool = new Turn();
        tool.setRole("tool");
        Turn assistant = new Turn();
        assistant.setRole("assistant");
        assistant.setAsrMs(100);
        assistant.setLlmMs(200);
        assistant.setTtsMs(300);
        Turn fallback = new Turn();
        fallback.setRole("system");
        fallback.setPlaybackStatus("FALLBACK");

        CallMetrics metrics = service.summarize(call, List.of(user, tool, assistant, fallback), "trace-metrics-1", 2);

        assertEquals(2000, metrics.getRingMs());
        assertEquals(8000, metrics.getTalkMs());
        assertEquals(10000, metrics.getTotalMs());
        assertEquals(600, metrics.getFirstResponseMs());
        assertEquals(1, metrics.getBargeInCount());
        assertEquals(1, metrics.getFallbackCount());
        assertEquals(1, metrics.getToolCallCount());
        assertEquals(2, metrics.getRagHitCount());
        assertNotNull(service.get("metrics-call-1"));
        assertEquals(2, usageEvents.selectList(null).stream()
                .filter(e -> "metrics-call-1".equals(e.getCallId())).count());
    }
}
