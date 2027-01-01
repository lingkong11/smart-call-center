package com.smartcallcenter.ai.core;

import com.smartcallcenter.ai.tool.ToolExecutor;
import com.smartcallcenter.common.Cancellation;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Bounded model-decide -> tool-execute -> result-feedback -> re-decide loop. */
@Component
public class AgentLoop {

    public static final int DEFAULT_MAX_ROUNDS = 3;
    public static final long DEFAULT_ROUND_TIMEOUT_MS = 1500L;

    public record ToolEvent(String name, String args, String result, long latencyMs) {
    }

    public record LoopResult(String text, List<ToolEvent> toolEvents, int rounds,
                             boolean degraded, String degradeReason) {
    }

    private final LlmClient llm;
    private final ToolExecutor tools;
    private final ExecutorService pool = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "agent-loop");
        thread.setDaemon(true);
        return thread;
    });

    public AgentLoop(LlmClient llm, ToolExecutor tools) {
        this.llm = llm;
        this.tools = tools;
    }

    @PreDestroy
    public void shutdown() {
        pool.shutdownNow();
    }

    public LoopResult run(List<LlmClient.Message> messages, Map<String, LlmClient.ToolSpec> specs,
                          Cancellation cancellation, String fallbackText) {
        return run(messages, specs, cancellation, fallbackText, DEFAULT_MAX_ROUNDS, DEFAULT_ROUND_TIMEOUT_MS);
    }

    public LoopResult run(List<LlmClient.Message> messages, Map<String, LlmClient.ToolSpec> specs,
                          Cancellation cancellation, String fallbackText,
                          int maxRounds, long roundTimeoutMs) {
        List<LlmClient.Message> working = new ArrayList<>();
        if (messages != null) {
            working.addAll(messages);
        }
        Map<String, LlmClient.ToolSpec> effectiveSpecs = specs == null ? Map.of() : specs;
        int limit = Math.max(1, maxRounds);
        List<ToolEvent> events = new ArrayList<>();
        int rounds = 0;

        while (rounds < limit) {
            rounds++;
            Outcome<LlmClient.Reply> llmOutcome = timed(
                    () -> llm.complete(working, effectiveSpecs, cancellation),
                    roundTimeoutMs, "LLM_TIMEOUT", "LLM_ERROR");
            if (llmOutcome.reason() != null) {
                return new LoopResult(fallbackText, events, rounds, true, llmOutcome.reason());
            }
            LlmClient.Reply reply = llmOutcome.value();
            if (reply == null) {
                return new LoopResult(fallbackText, events, rounds, true, "LLM_EMPTY");
            }
            if (reply.toolName() == null || reply.toolName().isBlank()
                    || !effectiveSpecs.containsKey(reply.toolName())) {
                return new LoopResult(reply.text() == null ? "" : reply.text(),
                        events, rounds, false, "NONE");
            }

            String toolName = reply.toolName();
            String args = reply.toolArgs();
            long start = System.nanoTime();
            Outcome<String> toolOutcome = timed(() -> tools.invoke(toolName, args),
                    roundTimeoutMs, "TOOL_TIMEOUT", "TOOL_ERROR");
            long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            events.add(new ToolEvent(toolName, args,
                    toolOutcome.value() == null ? "{\"error\":\"" + toolOutcome.reason() + "\"}" : toolOutcome.value(),
                    latencyMs));
            if (toolOutcome.reason() != null) {
                return new LoopResult(fallbackText, events, rounds, true, toolOutcome.reason());
            }
            working.add(new LlmClient.Message("tool", toolName + ":" + toolOutcome.value()));
        }

        Outcome<LlmClient.Reply> finalOutcome = timed(
                () -> llm.complete(working, Map.of(), cancellation),
                roundTimeoutMs, "LLM_TIMEOUT", "LLM_ERROR");
        String text = finalOutcome.value() == null || finalOutcome.value().text() == null
                ? fallbackText : finalOutcome.value().text();
        String reason = finalOutcome.reason() == null ? "TOOL_ROUND_LIMIT" : finalOutcome.reason();
        return new LoopResult(text, events, rounds + 1, true, reason);
    }

    private <T> Outcome<T> timed(Callable<T> action, long timeoutMs,
                                 String timeoutReason, String errorReason) {
        CompletableFuture<T> future = CompletableFuture.supplyAsync(() -> {
            try {
                return action.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, pool);
        try {
            return new Outcome<>(future.get(timeoutMs, TimeUnit.MILLISECONDS), null);
        } catch (TimeoutException e) {
            future.cancel(true);
            return new Outcome<>(null, timeoutReason);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return new Outcome<>(null, errorReason);
        } catch (Exception e) {
            future.cancel(true);
            return new Outcome<>(null, errorReason);
        }
    }

    private record Outcome<T>(T value, String reason) {
    }
}
