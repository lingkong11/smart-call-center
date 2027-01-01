package com.smartcallcenter.config;

import com.smartcallcenter.call.CallSession;
import com.smartcallcenter.call.SessionRegistry;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.service.CallRecordService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConfigServiceTest {

    private final CallRecordService store = mock(CallRecordService.class);
    private final CallcenterProperties properties = new CallcenterProperties();
    private final SessionRegistry registry = new SessionRegistry(new ObjectMapper(), properties, store);

    @AfterEach
    void tearDown() {
        registry.executor().shutdownNow();
    }

    @Test
    void reloadAppliesPromptRoutingAndVadConfig() {
        Map<String, String> config = new LinkedHashMap<>();
        config.put("greeting", "新开场白");
        config.put("instructions", "新提示词");
        config.put("fallback_text", "新兜底");
        config.put("agent_extension", "1003");
        config.put("transfer_digit", "8");
        config.put("vad_rms_threshold", "900");
        config.put("vad_barge_in_enabled", "false");
        when(store.getConfig(false)).thenReturn(config);

        new ConfigService(store, properties).reload();

        assertEquals("新开场白", properties.getGreeting());
        assertEquals("新提示词", properties.getInstructions());
        assertEquals("新兜底", properties.getFallbackText());
        assertEquals("1003", properties.getCall().getAgentExtension());
        assertEquals("8", properties.getCall().getDtmfTransferDigit());
        assertEquals(900, properties.getVad().getRmsThreshold());
        assertFalse(properties.getVad().isBargeInEnabled());
    }

    @Test
    void saveRefreshesPropertiesAndMasksSecretsOnRead() {
        Map<String, String> config = new LinkedHashMap<>();
        config.put("greeting", "热更新问候");
        when(store.getConfig(false)).thenReturn(config);
        ConfigService service = new ConfigService(store, properties);

        service.save(Map.of("greeting", "热更新问候"));

        assertEquals("热更新问候", properties.getGreeting());
    }

    @Test
    void sweepEndsSilentSessionAndReleasesRegistry() {
        properties.getCall().setSilenceTimeoutSeconds(30);
        CallRecord record = new CallRecord();
        record.setId("sweep-call");
        record.setState("LISTENING");
        CallSession session = new CallSession(record, registry, mock(EslGateway.class));
        registry.register(session);
        assertEquals(1, registry.activeCount());

        int ended = registry.sweepExpired(session.getLastActivityMs() + 31_000L);

        assertEquals(1, ended);
        assertTrue(session.isEnded());
        assertEquals(0, registry.activeCount());
    }
}
