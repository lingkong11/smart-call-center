package com.smartcallcenter.ai.core;

import com.smartcallcenter.ai.tool.ToolExecutor;
import com.smartcallcenter.common.Cancellation;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentLoopTest {

    private final Cancellation cancellation = new Cancellation();
    private final Map<String, LlmClient.ToolSpec> specs = Map.of(
            "query_order", new LlmClient.ToolSpec("query_order", "查询订单", "{}"));

    @Test
    void directReplyCompletesInOneRound() {
        AgentLoop loop = new AgentLoop((messages, tools, c) -> reply("您好，请问需要什么帮助？"),
                (name, args) -> "{}");

        AgentLoop.LoopResult result = loop.run(List.of(), specs, cancellation, "兜底文案");

        assertFalse(result.degraded());
        assertEquals("NONE", result.degradeReason());
        assertEquals(1, result.rounds());
        assertTrue(result.toolEvents().isEmpty());
        assertEquals("您好，请问需要什么帮助？", result.text());
    }

    @Test
    void toolDecisionExecutionFeedbackAndRedecision() {
        Deque<LlmClient.Reply> replies = new ArrayDeque<>(List.of(
                tool("query_order", "{\"key\":\"20260001\"}"),
                reply("订单 20260001 已发货")));
        List<List<LlmClient.Message>> seen = new ArrayList<>();
        LlmClient llm = (messages, tools, c) -> {
            seen.add(new ArrayList<>(messages));
            return replies.pollFirst();
        };
        AgentLoop loop = new AgentLoop(llm,
                (name, args) -> "{\"orders\":[{\"order_no\":\"20260001\",\"status\":\"已发货\"}]}");

        AgentLoop.LoopResult result = loop.run(List.of(new LlmClient.Message("user", "查订单")),
                specs, cancellation, "兜底文案", 3, 1500L);

        assertFalse(result.degraded());
        assertEquals(2, result.rounds());
        assertEquals(1, result.toolEvents().size());
        assertEquals("query_order", result.toolEvents().get(0).name());
        assertTrue(result.toolEvents().get(0).result().contains("已发货"));
        assertTrue(seen.get(1).stream().anyMatch(m -> "tool".equals(m.role())
                && m.content().contains("已发货")));
        assertEquals("订单 20260001 已发货", result.text());
    }

    @Test
    void roundLimitTerminatesAndRepliesUsingCollectedToolResults() {
        LlmClient llm = (messages, tools, c) -> tools.isEmpty()
                ? reply("已根据查询结果为您说明")
                : tool("query_order", "{\"key\":\"20260001\"}");
        ToolExecutor executor = (name, args) -> "{\"orders\":[{\"status\":\"派送中\"}]}";
        AgentLoop loop = new AgentLoop(llm, executor);

        AgentLoop.LoopResult result = loop.run(List.of(), specs, cancellation,
                "兜底文案", 2, 500L);

        assertTrue(result.degraded());
        assertEquals("TOOL_ROUND_LIMIT", result.degradeReason());
        assertEquals(2, result.toolEvents().size());
        assertEquals("已根据查询结果为您说明", result.text());
    }

    @Test
    void llmTimeoutAndToolFailureFallBackWithoutBlocking() {
        AgentLoop slow = new AgentLoop((messages, tools, c) -> {
            try {
                Thread.sleep(400L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return reply("迟到的回复");
        }, (name, args) -> "{}");
        AgentLoop.LoopResult timeout = slow.run(List.of(), specs, cancellation,
                "系统繁忙，请稍后再试", 2, 80L);
        assertTrue(timeout.degraded());
        assertEquals("LLM_TIMEOUT", timeout.degradeReason());
        assertEquals("系统繁忙，请稍后再试", timeout.text());

        AgentLoop brokenTool = new AgentLoop(
                (messages, tools, c) -> tool("query_order", "{}"),
                (name, args) -> {
                    throw new IllegalStateException("tool down");
                });
        AgentLoop.LoopResult failed = brokenTool.run(List.of(), specs, cancellation,
                "系统繁忙，请稍后再试", 2, 500L);
        assertTrue(failed.degraded());
        assertEquals("TOOL_ERROR", failed.degradeReason());
        assertEquals(1, failed.toolEvents().size());
        assertEquals("系统繁忙，请稍后再试", failed.text());
    }

    @Test
    void intentSlotsAndStageAreExtractedDeterministically() {
        IntentParser parser = new IntentParser();
        IntentParser.IntentResult order = parser.parse("帮我查订单 20260001，手机 13812345678", "GREETING");
        assertEquals("ORDER_QUERY", order.intent());
        assertEquals("20260001", order.slots().get("order_no"));
        assertEquals("13812345678", order.slots().get("phone"));
        assertEquals("RESOLVING", order.stage());

        IntentParser.IntentResult transfer = parser.parse("我要转人工", "COLLECTING");
        assertEquals("TRANSFER_HUMAN", transfer.intent());
        assertEquals("TRANSFERRING", transfer.stage());
    }

    private static LlmClient.Reply reply(String text) {
        return new LlmClient.Reply(text, null, null);
    }

    private static LlmClient.Reply tool(String name, String args) {
        return new LlmClient.Reply("", name, args);
    }
}
