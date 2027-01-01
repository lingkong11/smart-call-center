package com.smartcallcenter.ai.core;

import com.smartcallcenter.ai.tool.ToolRegistry;
import com.smartcallcenter.common.Cancellation;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic rule-based fallback when no LLM endpoint is configured. */
public class OfflineLlmClient implements LlmClient {

    private static final Pattern ORDER_NO = Pattern.compile("\\d{6,}");
    private static final Pattern SHORT_KEY = Pattern.compile("(?<!\\d)\\d{3,4}(?!\\d)");

    @Override
    public Reply complete(List<Message> messages, Map<String, ToolSpec> tools, Cancellation cancellation) {
        cancellation.throwIfCancelled();
        if (messages == null || messages.isEmpty()) {
            return new Reply("您好，请问有什么可以帮您？", null, null);
        }
        Message last = messages.get(messages.size() - 1);
        if ("tool".equals(last.role())) {
            return new Reply("已为您查询到订单信息：" + last.content(), null, null);
        }
        String text = last.content() == null ? "" : last.content();
        if (text.contains("转人工") || text.contains("人工") || text.contains("坐席")) {
            return new Reply("[TRANSFER] 正在为您转接人工坐席，请稍候。", null, null);
        }
        if (text.contains("订单") || text.contains("快递") || text.contains("物流") || text.contains("发货")) {
            Matcher longNo = ORDER_NO.matcher(text);
            Matcher shortNo = SHORT_KEY.matcher(text);
            String key = longNo.find() ? longNo.group() : (shortNo.find() ? shortNo.group() : "1001");
            return new Reply(null, ToolRegistry.QUERY_ORDER, "{\"key\":\"" + key + "\"}");
        }
        return new Reply("已收到您的问题。我可以帮您查询订单，或按 9 键转接人工坐席。", null, null);
    }
}
