package com.smartcallcenter.ai.tool;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ToolRegistryTest {

    @Autowired
    private ToolRegistry registry;

    @Test
    void queryOrderByPhoneReturnsSeededOrders() {
        String json = registry.queryOrder("1001");
        assertTrue(json.contains("20260001"), json);
        assertTrue(json.contains("智能降噪耳机"), json);
        assertTrue(json.contains("20260002"), json);
    }

    @Test
    void queryOrderByOrderNoMatchesSingleRow() {
        String json = registry.queryOrder("20260003");
        assertTrue(json.contains("蓝牙音箱"), json);
        assertFalse(json.contains("20260001"), json);
    }

    @Test
    void queryOrderWithUnknownKeyReturnsEmptyResult() {
        String json = registry.queryOrder("99999999");
        assertTrue(json.contains("\"orders\":[]"), json);
    }

    @Test
    void invokeAcceptsPhoneAndBlankJson() {
        String byPhone = registry.invoke("query_order", "{\"phone\":\"1002\"}");
        assertTrue(byPhone.contains("20260003"), byPhone);
        assertTrue(registry.invoke("query_order", "{}").contains("\"orders\":[]"));
        assertTrue(registry.queryOrder(null).contains("\"orders\":[]"));
    }

    @Test
    void invokeRejectsUnknownTool() {
        assertEquals("{\"error\":\"unknown_tool\"}", registry.invoke("delete_all", "{}"));
    }
}
