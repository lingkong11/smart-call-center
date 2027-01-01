package com.smartcallcenter.store.service;

import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.entity.Turn;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CallRecordServiceTest {

    @Autowired
    private CallRecordService service;

    @Test
    void callAndTurnPersistenceRoundTrip() {
        CallRecord record = new CallRecord();
        record.setId("service-test-call");
        record.setDirection("inbound");
        record.setState("GREETING");
        record.setStatus("ACTIVE");
        record.setTransferCount(0);
        service.createCall(record);

        assertNotNull(service.getCall("service-test-call"));
        record.setState("ENDED");
        record.setStatus("COMPLETED");
        service.updateCall(record);
        assertEquals("ENDED", service.getCall("service-test-call").getState());
        assertTrue(service.listCalls("COMPLETED", 1, 20).getRecords().stream()
                .anyMatch(item -> "service-test-call".equals(item.getId())));

        Turn turn = new Turn();
        turn.setCallId("service-test-call");
        turn.setSeq(1);
        turn.setRole("user");
        turn.setText("查订单");
        service.appendTurn(turn);
        List<Turn> turns = service.listTurns("service-test-call");
        assertEquals(1, turns.size());
        assertEquals("查订单", turns.get(0).getText());
    }

    @Test
    void configSaveKeepsMaskedAndBlankSecrets() {
        service.saveConfig(Map.of("llm_api_key", "sk-unit-test", "fallback_text", "稍后重试"));
        assertEquals("稍后重试", service.getConfig(true).get("fallback_text"));
        assertEquals("****", service.getConfig(true).get("llm_api_key"));
        assertEquals("sk-unit-test", service.getConfig(false).get("llm_api_key"));

        service.saveConfig(Map.of("custom_setting", "new-value", "llm_api_key", "****", "tts_token", ""));
        assertEquals("new-value", service.getConfig(false).get("custom_setting"));
        assertEquals("sk-unit-test", service.getConfig(false).get("llm_api_key"));
    }
}
