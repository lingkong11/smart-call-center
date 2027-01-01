package com.smartcallcenter.web;

import com.smartcallcenter.call.CallSession;
import com.smartcallcenter.call.SessionRegistry;
import com.smartcallcenter.call.TransferStrategy;
import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.config.ConfigService;
import com.smartcallcenter.fs.CallEventListener;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.metrics.UsageRecorder;
import com.smartcallcenter.policy.AllowAllPolicy;
import com.smartcallcenter.policy.CallPolicy;
import com.smartcallcenter.store.service.CallRecordService;
import com.smartcallcenter.trunk.LocalExtensionProvider;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CallControllerTest {

    private final SessionRegistry registry = mock(SessionRegistry.class);
    private final EslGateway esl = mock(EslGateway.class);
    private final CallEventListener listener = mock(CallEventListener.class);
    private final CallRecordService store = mock(CallRecordService.class);
    private final CallcenterProperties properties = new CallcenterProperties();
    private final ConfigService configService = mock(ConfigService.class);
    private final CallController controller = new CallController(
            registry, esl, listener, store, properties, configService,
            new LocalExtensionProvider(properties), new AllowAllPolicy(), mock(UsageRecorder.class));

    @Test
    void outboundReturnsCallIdAndJobUuid() {
        when(esl.isConnected()).thenReturn(true);
        when(esl.bgapi(anyString(), anyString())).thenReturn("job-1");
        when(listener.registerOutbound(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(mock(CallSession.class));

        Map<String, Object> result = controller.outbound(
                new CallController.OutboundRequest("1001", "你好", "客服", "default"));

        assertEquals("CREATED", result.get("state"));
        assertEquals("job-1", result.get("jobUuid"));
        assertTrue(result.containsKey("callId"));
    }

    @Test
    void outboundRejectsInvalidCalleeAndDisconnectedEsl() {
        assertThrows(IllegalArgumentException.class,
                () -> controller.outbound(new CallController.OutboundRequest("bad!", null, null, null)));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.outbound(new CallController.OutboundRequest("1001", null, null, null)));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
    }

    @Test
    void hangupAndTransferRejectUnknownCalls() {
        ResponseStatusException hangup = assertThrows(ResponseStatusException.class,
                () -> controller.hangup("missing"));
        assertEquals(HttpStatus.NOT_FOUND, hangup.getStatusCode());
        ResponseStatusException transfer = assertThrows(ResponseStatusException.class,
                () -> controller.transfer("missing", new CallController.TransferRequest(null)));
        assertEquals(HttpStatus.NOT_FOUND, transfer.getStatusCode());
    }

    @Test
    void hangupEndsActiveSession() {
        CallSession session = mock(CallSession.class);
        when(registry.get("active")).thenReturn(session);

        Map<String, Object> result = controller.hangup("active");

        assertEquals("HANGUP_SENT", result.get("result"));
        verify(esl).hangup("active");
        verify(session).onHangup("API_HANGUP");
    }

    @Test
    void transferReturnsBridgeDetailsAndReportsConflict() {
        CallSession session = mock(CallSession.class);
        when(registry.get("active")).thenReturn(session);
        when(session.getState()).thenReturn(com.smartcallcenter.call.CallState.TRANSFERRING);
        when(session.transferToAgent("1002")).thenReturn(
                new TransferStrategy.TransferResult("active", "b-leg", "job-2"));

        Map<String, Object> result = controller.transfer("active", new CallController.TransferRequest("1002"));
        assertEquals("b-leg", result.get("bLegUuid"));
        assertEquals("job-2", result.get("jobUuid"));

        when(session.transferToAgent("1002")).thenReturn(null);
        ResponseStatusException conflict = assertThrows(ResponseStatusException.class,
                () -> controller.transfer("active", new CallController.TransferRequest("1002")));
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
    }

    @Test
    void policyDenyBlocksOriginate() {
        when(esl.isConnected()).thenReturn(true);
        CallPolicy deny = callee -> CallPolicy.Decision.deny("CALLEE_BLOCKED");
        CallController guarded = new CallController(registry, esl, listener, store, properties,
                configService, new LocalExtensionProvider(properties), deny, mock(UsageRecorder.class));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> guarded.outbound(new CallController.OutboundRequest("1001", null, null, null)));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(esl, never()).bgapi(anyString(), anyString());
    }

    @Test
    void doctorReadsModelSettingsFromConfigService() {
        when(esl.isConnected()).thenReturn(true);
        when(configService.modelSettings()).thenReturn(Map.of("asr_ws_url", "ws://a",
                "llm_api_key", "sk-test", "tts_ws_url", "ws://t"));

        Map<String, Object> doctor = controller.doctor();

        assertEquals(true, doctor.get("modelConfigured"));
        assertEquals("online", doctor.get("aiMode"));
        assertEquals("MVP-ready", doctor.get("stage"));
    }
}
