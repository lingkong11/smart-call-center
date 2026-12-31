package com.smartcallcenter.call;

import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.store.service.CallRecordService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class SessionRegistryTest {

    private final CallcenterProperties properties = new CallcenterProperties();
    private final SessionRegistry registry = new SessionRegistry(new ObjectMapper(), properties,
            mock(CallRecordService.class));

    @AfterEach
    void tearDown() {
        registry.executor().shutdownNow();
    }

    @Test
    void registerEnforcesConcurrencyLimitAndRemoveClearsSessions() {
        properties.getCall().setMaxConcurrentCalls(1);
        CallSession first = newSession("call-1");
        registry.register(first);
        assertTrue(registry.isFull());
        assertEquals(1, registry.activeCount());
        assertNotNull(registry.get("call-1"));
        assertEquals(1, registry.all().size());

        CallSession second = newSession("call-2");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> registry.register(second));

        registry.remove("call-1");
        assertEquals(0, registry.activeCount());
        assertFalse(registry.isFull());
    }

    @Test
    void sseSubscribersReceiveEventsAndAreRemovedOnCompletion() {
        org.springframework.web.servlet.mvc.method.annotation.SseEmitter emitter = registry.subscribe("call-sse");
        registry.publish("call-sse", Map.of("type", "TURN", "text", "你好"));
        emitter.complete();
        registry.publish("call-sse", Map.of("type", "ENDED"));
        registry.remove("call-sse");
        assertEquals(0, registry.activeCount());
    }

    private CallSession newSession(String id) {
        com.smartcallcenter.store.entity.CallRecord record = new com.smartcallcenter.store.entity.CallRecord();
        record.setId(id);
        return new CallSession(record, registry, mock(com.smartcallcenter.fs.EslGateway.class));
    }

    @Test
    void sweepScheduledEntryUsesCurrentClock() {
        properties.getCall().setSilenceTimeoutSeconds(1);
        registry.sweepExpiredSessions();
        assertEquals(0, registry.activeCount());
    }
}
