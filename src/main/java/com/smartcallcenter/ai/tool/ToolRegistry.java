package com.smartcallcenter.ai.tool;

import com.smartcallcenter.ai.core.LlmClient;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smartcallcenter.store.entity.Order;
import com.smartcallcenter.store.mapper.OrderMapper;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Business tools exposed to the LLM through OpenAI-compatible function calling. */
@Component
public class ToolRegistry implements ToolExecutor {

    public static final String QUERY_ORDER = "query_order";

    public static final Map<String, LlmClient.ToolSpec> QUERY_ORDER_ONLY = Map.of(
            QUERY_ORDER, new LlmClient.ToolSpec(
                    QUERY_ORDER,
                    "根据手机号或订单号查询订单状态、金额、商品与预计送达时间",
                    "{\"type\":\"object\",\"properties\":{\"key\":{\"type\":\"string\",\"description\":\"手机号或订单号\"}},\"required\":[\"key\"]}"));

    private final OrderMapper orderMapper;
    private final ObjectMapper objectMapper;

    public ToolRegistry(OrderMapper orderMapper, ObjectMapper objectMapper) {
        this.orderMapper = orderMapper;
        this.objectMapper = objectMapper;
    }

    public String invoke(String name, String argsJson) {
        if (!QUERY_ORDER.equals(name)) {
            return "{\"error\":\"unknown_tool\"}";
        }
        return queryOrder(extractKey(argsJson));
    }

    public String queryOrder(String key) {
        String needle = key == null ? "" : key.trim();
        List<Map<String, Object>> rows = new ArrayList<>();
        if (!needle.isEmpty()) {
            List<Order> orders = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                    .eq(Order::getOrderNo, needle)
                    .or()
                    .eq(Order::getCustomerPhone, needle));
            for (Order order : orders) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("order_no", order.getOrderNo());
                row.put("customer_phone", order.getCustomerPhone());
                row.put("status", order.getStatus());
                row.put("amount", order.getAmount());
                row.put("product", order.getProduct());
                row.put("eta", order.getEta());
                rows.add(row);
            }
        }
        return objectMapper.writeValueAsString(Map.of("orders", rows));
    }

    private String extractKey(String argsJson) {
        if (argsJson == null || argsJson.isBlank()) {
            return "";
        }
        try {
            JsonNode node = objectMapper.readTree(argsJson);
            for (String field : List.of("key", "phone", "order_no", "customer_phone")) {
                String value = node.path(field).asText("");
                if (!value.isBlank()) {
                    return value.trim();
                }
            }
        } catch (Exception ignored) {
            // Tool arguments from a model may be plain text instead of JSON.
        }
        return argsJson.replace("\"", "").trim();
    }
}
