package com.smartcallcenter.call;

import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.fs.EslGateway;
import com.smartcallcenter.store.entity.CallRecord;
import com.smartcallcenter.store.service.CallRecordService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferStrategyTest {

    private final CallRecordService store = mock(CallRecordService.class);
    private final EslGateway esl = mock(EslGateway.class);
    private final SessionRegistry registry = new SessionRegistry(new ObjectMapper(), new CallcenterProperties(), store);
    private final String callId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";

    @BeforeEach
    void setUp() {
        when(esl.isExtensionRegistered("1002")).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        registry.executor().shutdownNow();
    }

    private CallSession newSession() {
        CallRecord record = new CallRecord();
        record.setId(callId);
        record.setDirection("inbound");
        record.setState("CREATED");
        record.setStatus("ACTIVE");
        CallSession session = new CallSession(record, registry, esl);
        registry.register(session);
        return session;
    }

    @Test
    void bridgeStrategyOriginatesAgentBlegAndReturnsJobUuid() {
        when(esl.originateAgent(eq("1002"), any(), eq(callId), any())).thenReturn("job-uuid-1");
        CallSession session = newSession();

        TransferStrategy.TransferResult result = new BridgeTransferStrategy(esl)
                .transfer(session, "1002");

        assertNotNull(result);
        assertEquals("job-uuid-1", result.jobUuid());
        assertEquals(callId, result.aLegUuid());
        verify(esl).originateAgent(eq("1002"), eq(result.bLegUuid()), eq(callId), eq(Map.of()));
    }

    @Test
    void agentAnswerBridgesThenHangupReturnsToAiWithAudioForkRestarted() {
        when(esl.originateAgent(eq("1002"), any(), eq(callId), any())).thenReturn("job-uuid-2");
        registry.setTransferStrategy(new BridgeTransferStrategy(esl));
        CallSession session = newSession();
        session.onChannelAnswer();

        TransferStrategy.TransferResult result = session.transferToAgent("1002");
        assertNotNull(result);
        assertEquals(CallState.TRANSFERRING, session.getState());
        verify(esl, org.mockito.Mockito.never()).audioForkStop(callId);

        session.onAgentAnswered(result.bLegUuid());
        verify(esl).audioForkStop(callId);
        verify(esl).bridge(callId, result.bLegUuid());

        session.onAgentHangup(result.bLegUuid());
        assertEquals(CallState.LISTENING, session.getState());
        assertEquals(1, session.getRecord().getTransferCount());
        verify(esl, atLeastOnce()).audioForkStart(eq(callId), any(), eq(callId), eq(true), eq(8000));
    }

    @Test
    void dtmfTransferTriggersStrategy() {
        when(esl.originateAgent(eq("1002"), any(), eq(callId), any())).thenReturn("job-uuid-3");
        TransferStrategy strategy = mock(TransferStrategy.class);
        when(strategy.transfer(any(), eq("1002"))).thenReturn(
                new TransferStrategy.TransferResult(callId, "b-leg-3", "job-uuid-3"));
        registry.setTransferStrategy(strategy);
        CallSession session = newSession();

        session.onDtmf("9");

        assertEquals(CallState.TRANSFERRING, session.getState());
        verify(strategy, times(1)).transfer(session, "1002");
    }

    @Test
    void agentOriginateFailureReturnsToAiImmediately() {
        when(esl.originateAgent(eq("1002"), any(), eq(callId), any()))
                .thenReturn("-ERR USER_NOT_REGISTERED");
        registry.setTransferStrategy(new BridgeTransferStrategy(esl));
        CallSession session = newSession();
        session.onChannelAnswer();

        assertNull(session.transferToAgent("1002"));
        assertEquals(CallState.LISTENING, session.getState());
        assertEquals(0, session.getRecord().getTransferCount());
        verify(esl, org.mockito.Mockito.never()).audioForkStop(callId);
        org.mockito.ArgumentCaptor<com.smartcallcenter.store.entity.Turn> captor =
                org.mockito.ArgumentCaptor.forClass(com.smartcallcenter.store.entity.Turn.class);
        verify(store, atLeastOnce()).appendTurn(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(t -> "FAILED".equals(t.getPlaybackStatus())));
    }

    @Test
    void unregisteredAgentReturnsToAiWithoutOriginate() {
        when(esl.isExtensionRegistered("1002")).thenReturn(false);
        registry.setTransferStrategy(new BridgeTransferStrategy(esl));
        CallSession session = newSession();
        session.onChannelAnswer();

        assertNull(session.transferToAgent("1002"));
        assertEquals(CallState.LISTENING, session.getState());
        verify(esl, org.mockito.Mockito.never()).originateAgent(any(), any(), any(), any());
        verify(esl, org.mockito.Mockito.never()).audioForkStop(callId);
    }

    @Test
    void transferLimitPreventsEndlessLoop() {
        when(esl.originateAgent(eq("1002"), any(), eq(callId), any())).thenReturn("job");
        registry.setTransferStrategy(new BridgeTransferStrategy(esl));
        CallSession session = newSession();
        for (int i = 0; i < 3; i++) {
            TransferStrategy.TransferResult result = session.transferToAgent("1002");
            assertNotNull(result);
            session.onAgentHangup(result.bLegUuid());
        }
        assertNull(session.transferToAgent("1002"));
        assertEquals(3, session.getRecord().getTransferCount());
    }
}
