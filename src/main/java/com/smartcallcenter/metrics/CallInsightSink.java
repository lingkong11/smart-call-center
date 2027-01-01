package com.smartcallcenter.metrics;

import com.smartcallcenter.ai.core.InsightAnalyzer;
import org.springframework.stereotype.Component;

/** Persists post-call analytics under the propagated tenant context. */
@Component
public class CallInsightSink implements InsightAnalyzer.InsightSink {

    private final CallInsightMapper mapper;

    public CallInsightSink(CallInsightMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void save(InsightAnalyzer.Insight insight) {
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
        if (mapper.selectById(insight.callId()) == null) {
            mapper.insert(row);
        } else {
            mapper.updateById(row);
        }
    }
}
