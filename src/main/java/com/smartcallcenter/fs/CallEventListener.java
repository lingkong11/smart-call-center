package com.smartcallcenter.fs;

import com.smartcallcenter.call.CallSession;
import com.smartcallcenter.call.SessionRegistry;
import com.smartcallcenter.store.entity.CallRecord;
import link.thingscloud.freeswitch.esl.IEslEventListener;
import link.thingscloud.freeswitch.esl.transport.event.EslEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/** Translates FreeSWITCH ESL events into CallSession state-machine transitions. */
@Component
public class CallEventListener implements IEslEventListener {

    private static final Logger log = LoggerFactory.getLogger(CallEventListener.class);

    private final SessionRegistry registry;
    private final EslGateway esl;

    public CallEventListener(SessionRegistry registry, @Lazy EslGateway esl) {
        this.registry = registry;
        this.esl = esl;
    }

    @Override
    public void eventReceived(String addr, EslEvent event) {
        String name = event.getEventName();
        Map<String, String> headers = event.getEventHeaders();
        if (name == null || headers == null) {
            return;
        }
        String uuid = headers.get("Unique-ID");
        String bridgeTo = headers.get("bridge_to");
        if (bridgeTo != null && !bridgeTo.isBlank()) {
            CallSession aLeg = registry.get(bridgeTo);
            if (aLeg != null) {
                if ("CHANNEL_ANSWER".equals(name)) {
                    aLeg.onAgentAnswered(uuid);
                } else if ("CHANNEL_HANGUP_COMPLETE".equals(name)) {
                    aLeg.onAgentHangup(uuid);
                }
            }
            return;
        }
        String callId = headers.getOrDefault("call_id", uuid);
        if (callId == null || callId.isBlank()) {
            return;
        }
        try {
            switch (name) {
                case "CHANNEL_CREATE" -> onChannelCreate(callId, headers);
                case "CHANNEL_ANSWER" -> {
                    CallSession session = registry.get(callId);
                    if (session != null) {
                        session.onChannelAnswer();
                    }
                }
                case "CHANNEL_HANGUP_COMPLETE" -> {
                    CallSession session = registry.get(callId);
                    if (session != null) {
                        session.onHangup(headers.getOrDefault("Hangup-Cause", "UNKNOWN"));
                    } else if (uuid != null) {
                        for (CallSession candidate : registry.all()) {
                            if (uuid.equals(candidate.getBridgeLegUuid())) {
                                candidate.onAgentHangup(uuid);
                                break;
                            }
                        }
                    }
                }
                case "DTMF" -> {
                    CallSession session = registry.get(callId);
                    if (session != null) {
                        session.onDtmf(headers.get("DTMF-Digit"));
                    }
                }
                default -> {
                    if (name.startsWith("mod_audio_fork::")) {
                        CallSession session = registry.get(callId);
                        if (session != null) {
                            String body = String.join("\n", event.getEventBodyLines());
                            session.onForkEvent(name.substring("mod_audio_fork::".length()), body);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("Error handling ESL event {} for call {}", name, callId, e);
        }
    }

    private void onChannelCreate(String callId, Map<String, String> headers) {
        CallSession existing = registry.get(callId);
        if (existing != null) {
            existing.onChannelCreate(headers.get("Caller-Caller-ID-Number"), headers.get("Caller-Destination-Number"));
            return;
        }
        String destination = headers.get("Caller-Destination-Number");
        String aiExtension = registry.properties().getCall().getAiExtension();
        if (aiExtension.equals(destination)) {
            if (registry.isFull()) {
                log.warn("Rejecting inbound call {}: concurrency limit reached", callId);
                return;
            }
            CallRecord record = new CallRecord();
            record.setId(callId);
            record.setDirection("inbound");
            record.setGreeting(registry.properties().getGreeting());
            record.setInstructions(registry.properties().getInstructions());
            record.setState("CREATED");
            record.setStatus("ACTIVE");
            record.setTransferCount(0);
            CallSession session = new CallSession(record, registry, esl);
            registry.register(session);
            session.onChannelCreate(headers.get("Caller-Caller-ID-Number"), destination);
        }
    }

    /** Pre-registers an outbound call so CHANNEL_ANSWER reuses the same session. */
    public CallSession registerOutbound(String callId, String callee, String greeting, String instructions) {
        CallRecord record = new CallRecord();
        record.setId(callId);
        record.setDirection("outbound");
        record.setCalleeNumber(callee);
        record.setCallerNumber(registry.properties().getCall().getAiExtension());
        record.setGreeting(greeting);
        record.setInstructions(instructions);
        record.setState("CREATED");
        record.setStatus("ACTIVE");
        record.setTransferCount(0);
        CallSession session = new CallSession(record, registry, esl);
        registry.register(session);
        registry.store().createCall(record);
        return session;
    }

    @Override
    public void backgroundJobResultReceived(String addr, EslEvent event) {
        log.debug("ESL background job result: {}", event.getEventName());
    }

    public static String newCallId() {
        return UUID.randomUUID().toString();
    }
}
