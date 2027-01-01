package com.smartcallcenter.ai.core;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic intent, slot and dialogue-stage extraction without extra model calls. */
@Component
public class IntentParser {

    private static final Pattern ORDER_NO = Pattern.compile("(?<!\\d)(\\d{8})(?!\\d)");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d{9})(?!\\d)");

    public record IntentResult(String intent, Map<String, String> slots, String stage) {
    }

    public IntentResult parse(String text, String currentStage) {
        String utterance = text == null ? "" : text.trim();
        Map<String, String> slots = new LinkedHashMap<>();
        Matcher order = ORDER_NO.matcher(utterance);
        if (order.find()) {
            slots.put("order_no", order.group(1));
        }
        Matcher phone = PHONE.matcher(utterance);
        if (phone.find()) {
            slots.put("phone", phone.group(1));
        }
        String intent = detectIntent(utterance);
        String stage = advanceStage(currentStage, intent, slots);
        return new IntentResult(intent, Map.copyOf(slots), stage);
    }

    private String detectIntent(String text) {
        if (text.contains("转人工") || text.contains("人工客服") || text.contains("找人工")) {
            return "TRANSFER_HUMAN";
        }
        if (text.contains("退货") || text.contains("退款")) {
            return "RETURN_POLICY";
        }
        if (text.contains("发票") || text.contains("开票")) {
            return "INVOICE";
        }
        if (text.contains("订单") || text.contains("物流") || text.contains("快递")
                || text.contains("发货") || text.contains("配送") || ORDER_NO.matcher(text).find()) {
            return "ORDER_QUERY";
        }
        if (text.contains("你好") || text.contains("您好") || text.contains("在吗")) {
            return "GREETING";
        }
        return "GENERAL";
    }

    private String advanceStage(String currentStage, String intent, Map<String, String> slots) {
        if ("GREETING".equals(intent)) {
            return "GREETING";
        }
        if ("TRANSFER_HUMAN".equals(intent)) {
            return "TRANSFERRING";
        }
        if ("ORDER_QUERY".equals(intent) && (slots.containsKey("order_no") || slots.containsKey("phone"))) {
            return "RESOLVING";
        }
        if (currentStage == null || currentStage.isBlank() || "CREATED".equals(currentStage)
                || "GREETING".equals(currentStage)) {
            return "COLLECTING";
        }
        return currentStage;
    }
}
