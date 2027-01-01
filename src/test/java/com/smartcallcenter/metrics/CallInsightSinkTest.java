package com.smartcallcenter.metrics;

import com.smartcallcenter.ai.core.InsightAnalyzer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CallInsightSinkTest {

    @Mock
    private CallInsightMapper mapper;

    private final InsightAnalyzer.Insight insight = new InsightAnalyzer.Insight(
            "insight-call-1", "客户咨询订单物流", "ORDER_QUERY", "NEUTRAL",
            "HIGH", true, "话术完整", "trace-insight");

    @Test
    void insertsNewInsightWithAllFields() {
        CallInsightSink sink = new CallInsightSink(mapper);
        when(mapper.selectById("insight-call-1")).thenReturn(null);

        sink.save(insight);

        ArgumentCaptor<CallInsight> captor = ArgumentCaptor.forClass(CallInsight.class);
        verify(mapper).insert(captor.capture());
        CallInsight row = captor.getValue();
        assertEquals("insight-call-1", row.getCallId());
        assertEquals("客户咨询订单物流", row.getSummary());
        assertEquals("ORDER_QUERY", row.getIntentTags());
        assertEquals("NEUTRAL", row.getSentimentTag());
        assertEquals("HIGH", row.getLeadGrade());
        assertTrue(row.getGoalAchieved());
        assertEquals("话术完整", row.getQaAdvice());
        assertEquals("trace-insight", row.getTraceId());
        assertNotNull(row.getCreatedAt());
    }

    @Test
    void updatesExistingInsight() {
        CallInsightSink sink = new CallInsightSink(mapper);
        when(mapper.selectById("insight-call-1")).thenReturn(new CallInsight());

        sink.save(insight);

        ArgumentCaptor<CallInsight> captor = ArgumentCaptor.forClass(CallInsight.class);
        verify(mapper).updateById(captor.capture());
        assertEquals("trace-insight", captor.getValue().getTraceId());
    }
}
