package com.smartcallcenter.ai.core;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/** Post-call analysis produced off the real-time audio path; persists through an inverted sink. */
@Component
public class InsightAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(InsightAnalyzer.class);

    public record TurnView(String role, String text, String intent, boolean degraded) {
    }

    public record Insight(String callId, String summary, String intentTags, String sentimentTag,
                          String leadGrade, boolean goalAchieved, String qaAdvice, String traceId) {
    }

    public interface InsightSink {
        void save(Insight insight);
    }

    private final InsightSink sink;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "post-call-insight");
        thread.setDaemon(true);
        return thread;
    });

    public InsightAnalyzer(InsightSink sink) {
        this.sink = sink;
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public void submitAsync(String callId, List<TurnView> turns, String traceId,
                            Function<Runnable, Runnable> contextPropagator) {
        Runnable task = () -> {
            try {
                sink.save(analyze(callId, turns, traceId));
            } catch (Exception e) {
                log.warn("Post-call insight failed for {}: {}", callId, e.getMessage());
            }
        };
        executor.submit(contextPropagator == null ? task : contextPropagator.apply(task));
    }

    public Insight analyze(String callId, List<TurnView> turns, String traceId) {
        List<TurnView> safe = turns == null ? List.of() : turns;
        Set<String> intents = new LinkedHashSet<>();
        List<String> utterances = new ArrayList<>();
        boolean degraded = false;
        boolean transfer = false;
        for (TurnView turn : safe) {
            if (turn.intent() != null && !turn.intent().isBlank()) {
                intents.add(turn.intent());
            }
            if ("TRANSFER_HUMAN".equals(turn.intent())) {
                transfer = true;
            }
            degraded |= turn.degraded();
            if ("user".equals(turn.role()) && turn.text() != null && !turn.text().isBlank()) {
                utterances.add(turn.text());
            }
        }
        String joined = String.join("；", utterances);
        String summary = "共 " + safe.size() + " 轮对话"
                + (joined.isEmpty() ? "，无有效用户发言" : "，用户关注：" + truncate(joined, 180));
        String sentiment = detectSentiment(joined);
        String leadGrade = grade(intents, safe.size(), transfer);
        boolean goalAchieved = safe.stream().anyMatch(t -> "assistant".equals(t.role())
                && t.text() != null && !t.text().isBlank() && !t.degraded());
        String qaAdvice = degraded
                ? "存在降级轮次，建议补充知识库并检查模型与检索连通性"
                : transfer ? "含人工转接，建议复核转接话术并由坐席跟进"
                        : "话术完整，建议保持开场身份确认与结论复述";
        return new Insight(callId, summary, String.join(",", intents), sentiment,
                leadGrade, goalAchieved, qaAdvice, traceId);
    }

    private static String detectSentiment(String text) {
        if (text.contains("投诉") || text.contains("不满") || text.contains("太差") || text.contains("退款")) {
            return "NEGATIVE";
        }
        if (text.contains("谢谢") || text.contains("满意") || text.contains("很好")) {
            return "POSITIVE";
        }
        return "NEUTRAL";
    }

    private static String grade(Set<String> intents, int turnCount, boolean transfer) {
        if (intents.contains("ORDER_QUERY") || intents.contains("RETURN_POLICY") || transfer) {
            return "HIGH";
        }
        if (turnCount >= 3 || intents.contains("INVOICE")) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
