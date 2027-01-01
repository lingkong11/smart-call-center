package com.smartcallcenter.ai.core;

import com.smartcallcenter.metrics.CallInsight;
import com.smartcallcenter.metrics.CallInsightMapper;
import com.smartcallcenter.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class InsightAnalyzerTest {

    @Autowired
    private InsightAnalyzer analyzer;

    @Autowired
    private CallInsightMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM call_insight");
        jdbc.update("MERGE INTO tenant (id, code, name, mode, active, created_at) KEY(id) "
                + "VALUES (2, 't2', '租户二', 'saas', TRUE, CURRENT_TIMESTAMP)");
        TenantContext.set(1L);
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    void analyzeProducesSummaryTagsGradeAndQaAdvice() {
        List<InsightAnalyzer.TurnView> turns = List.of(
                new InsightAnalyzer.TurnView("user", "查订单 20260001，我对配送很不满意", "ORDER_QUERY", false),
                new InsightAnalyzer.TurnView("assistant", "订单已发货，预计明日送达", "ORDER_QUERY", false));

        InsightAnalyzer.Insight insight = analyzer.analyze("insight-call-1", turns, "trace-insight");

        assertTrue(insight.summary().contains("用户关注"), insight.summary());
        assertEquals("ORDER_QUERY", insight.intentTags());
        assertEquals("NEGATIVE", insight.sentimentTag());
        assertEquals("HIGH", insight.leadGrade());
        assertTrue(insight.goalAchieved());
        assertTrue(insight.qaAdvice().contains("话术完整"));
        assertEquals("trace-insight", insight.traceId());
    }

    @Test
    void asyncSubmissionPreservesTenantContextAndPersistsInsight() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<InsightAnalyzer.Insight> seen = new AtomicReference<>();
        InsightAnalyzer local = new InsightAnalyzer(insight -> {
            seen.set(insight);
            mapper.insert(toRow(insight));
            latch.countDown();
        });
        List<InsightAnalyzer.TurnView> turns = List.of(
                new InsightAnalyzer.TurnView("user", "我要转人工", "TRANSFER_HUMAN", false),
                new InsightAnalyzer.TurnView("assistant", "正在为您转接", "TRANSFER_HUMAN", true));

        TenantContext.set(2L);
        local.submitAsync("insight-call-2", turns, "trace-2",
                task -> TenantContext.wrap(task));
        assertTrue(latch.await(3, TimeUnit.SECONDS));
        local.shutdown();

        assertEquals("trace-2", seen.get().traceId());
        assertFalse(seen.get().goalAchieved());
        assertTrue(seen.get().qaAdvice().contains("降级"));
        assertEquals(2, jdbc.queryForObject(
                "SELECT tenant_id FROM call_insight WHERE call_id = 'insight-call-2'", Integer.class));
        TenantContext.set(1L);
        assertEquals(null, mapper.selectById("insight-call-2"));
        TenantContext.set(2L);
        assertNotNull(mapper.selectById("insight-call-2"));
    }

    @Test
    void sinkFailureDoesNotPropagateToCallCompletion() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        InsightAnalyzer failing = new InsightAnalyzer(insight -> {
            latch.countDown();
            throw new IllegalStateException("db down");
        });
        failing.submitAsync("insight-call-3", List.of(), "trace-3", null);
        assertTrue(latch.await(3, TimeUnit.SECONDS));
        failing.shutdown();
        assertTrue(analyzer.analyze("insight-call-4", List.of(), "trace-4").summary().contains("0 轮"));
    }

    private static CallInsight toRow(InsightAnalyzer.Insight insight) {
        CallInsight row = new CallInsight();
        row.setCallId(insight.callId());
        row.setSummary(insight.summary());
        row.setIntentTags(insight.intentTags());
        row.setSentimentTag(insight.sentimentTag());
        row.setLeadGrade(insight.leadGrade());
        row.setGoalAchieved(insight.goalAchieved());
        row.setQaAdvice(insight.qaAdvice());
        row.setTraceId(insight.traceId());
        row.setCreatedAt(java.time.LocalDateTime.now());
        return row;
    }
}
