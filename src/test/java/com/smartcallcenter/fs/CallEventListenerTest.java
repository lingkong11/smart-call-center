package com.smartcallcenter.fs;

import com.smartcallcenter.call.CallSession;
import com.smartcallcenter.call.SessionRegistry;
import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.store.service.CallRecordService;
import link.thingscloud.freeswitch.esl.transport.event.EslEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CallEventListenerTest {

    private final CallRecordService store = mock(CallRecordService.class);
    private final EslGateway esl = mock(EslGateway.class);
    private final SessionRegistry registry = new SessionRegistry(new ObjectMapper(), new CallcenterProperties(), store);
    private final CallEventListener listener = new CallEventListener(registry, esl);

    @AfterEach
    void tearDown() {
        registry.executor().shutdownNow();
    }

    private static EslEvent event(String name, Map<String, String> headers) {
        EslEvent event = mock(EslEvent.class);
        when(event.getEventName()).thenReturn(name);
        when(event.getEventHeaders()).thenReturn(headers);
        when(event.getEventBodyLines()).thenReturn(List.of("{}"));
        return event;
    }

    private static Map<String, String> headers(String uuid, String destination) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Unique-ID", uuid);
        headers.put("Caller-Caller-ID-Number", "1001");
        headers.put("Caller-Destination-Number", destination);
        return headers;
    }

    @Test
    void inboundCreateAnswerHangupDrivesLifecycle() {
        String uuid = "call-inbound-1";
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers(uuid, "1000")));
        CallSession session = registry.get(uuid);
        assertNotNull(session);
        assertEquals("inbound", session.getRecord().getDirection());

        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_ANSWER", headers(uuid, "1000")));
        assertEquals(com.smartcallcenter.call.CallState.GREETING, session.getState());

        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_HANGUP_COMPLETE", headers(uuid, "1000")));
        assertNull(registry.get(uuid));
        assertEquals("UNKNOWN", session.getRecord().getEndReason());
    }

    @Test
    void nonAiDestinationIsIgnoredAndMissingHeadersAreSafe() {
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers("other-call", "1001")));
        assertNull(registry.get("other-call"));
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", Map.of()));
    }

    @Test
    void dtmfAndForkEventsReachSession() {
        String uuid = "call-dtmf-1";
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers(uuid, "1000")));
        CallSession session = registry.get(uuid);
        Map<String, String> dtmf = headers(uuid, "1000");
        dtmf.put("DTMF-Digit", "5");
        listener.eventReceived("127.0.0.1:8021", event("DTMF", dtmf));
        listener.eventReceived("127.0.0.1:8021", event("mod_audio_fork::connect", headers(uuid, "1000")));
        assertEquals(com.smartcallcenter.call.CallState.CREATED, session.getState());
    }

    @Test
    void bridgeToEventsRouteToAgentLegHandlers() {
        String aLeg = "a-leg-1";
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers(aLeg, "1000")));
        CallSession session = registry.get(aLeg);
        assertNotNull(session);
        com.smartcallcenter.call.TransferStrategy strategy = mock(com.smartcallcenter.call.TransferStrategy.class);
        when(strategy.transfer(session, "1002")).thenReturn(
                new com.smartcallcenter.call.TransferStrategy.TransferResult(aLeg, "b-leg-1", "job-1"));
        registry.setTransferStrategy(strategy);
        String bLeg = session.transferToAgent("1002").bLegUuid();
        Map<String, String> bHeaders = headers(bLeg, "1000");
        bHeaders.put("bridge_to", aLeg);

        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", bHeaders));
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_ANSWER", bHeaders));
        org.mockito.Mockito.verify(esl).bridge(aLeg, bLeg);
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_HANGUP_COMPLETE", bHeaders));
        assertEquals(1, session.getRecord().getTransferCount());
    }

    @Test
    void malformedOrUnknownEventsAreIgnoredWithoutThrowing() {
        listener.eventReceived("127.0.0.1:8021", event(null, Map.of()));
        EslEvent bad = mock(EslEvent.class);
        when(bad.getEventName()).thenReturn("CHANNEL_ANSWER");
        when(bad.getEventHeaders()).thenReturn(null);
        listener.eventReceived("127.0.0.1:8021", bad);
        when(bad.getEventHeaders()).thenReturn(headers("missing-call", "1000"));
        listener.eventReceived("127.0.0.1:8021", bad);
        listener.backgroundJobResultReceived("127.0.0.1:8021", event("BACKGROUND_JOB", Map.of()));
    }

    @Test
    void duplicateChannelCreateAndConcurrencyLimitAreHandled() {
        String uuid = "call-dup-1";
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers(uuid, "1000")));
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers(uuid, "1000")));
        assertEquals("1001", registry.get(uuid).getRecord().getCallerNumber());

        registry.properties().getCall().setMaxConcurrentCalls(1);
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers("call-rejected", "1000")));
        assertNull(registry.get("call-rejected"));
    }

    @Test
    void hangupWithoutBridgeHeaderFallsBackToBridgeLegUuid() {
        String aLeg = "a-leg-fallback";
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_CREATE", headers(aLeg, "1000")));
        CallSession session = registry.get(aLeg);
        com.smartcallcenter.call.TransferStrategy strategy = mock(com.smartcallcenter.call.TransferStrategy.class);
        when(strategy.transfer(session, "1002")).thenReturn(
                new com.smartcallcenter.call.TransferStrategy.TransferResult(aLeg, "b-fallback", "job"));
        registry.setTransferStrategy(strategy);
        String bLeg = session.transferToAgent("1002").bLegUuid();
        Map<String, String> hangupHeaders = headers(bLeg, "1000");
        hangupHeaders.put("Hangup-Cause", "NORMAL_CLEARING");
        listener.eventReceived("127.0.0.1:8021", event("CHANNEL_HANGUP_COMPLETE", hangupHeaders));
        assertEquals(1, session.getRecord().getTransferCount());
    }

    @Test
    void registerOutboundCreatesOutboundSession() {
        CallSession session = listener.registerOutbound("outbound-1", "1001", "你好", "客服");
        assertNotNull(registry.get("outbound-1"));
        assertEquals("outbound", session.getRecord().getDirection());
        assertEquals("你好", session.getRecord().getGreeting());
    }
}
