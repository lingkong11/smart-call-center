package com.smartcallcenter.call;

import com.smartcallcenter.fs.EslGateway;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/** Creates an agent B-leg with originate; bridging happens on CHANNEL_ANSWER of that B-leg. */
@Component
public class BridgeTransferStrategy implements TransferStrategy {

    private final EslGateway esl;

    public BridgeTransferStrategy(@Lazy EslGateway esl) {
        this.esl = esl;
    }

    @Override
    public TransferResult transfer(CallSession session, String agentExtension) {
        if (!esl.isExtensionRegistered(agentExtension)) {
            throw new IllegalStateException("Agent not registered: " + agentExtension);
        }
        String bLegUuid = UUID.randomUUID().toString();
        String jobUuid = esl.originateAgent(agentExtension, bLegUuid, session.getCallId(), Map.of());
        if (jobUuid != null && jobUuid.startsWith("-ERR")) {
            throw new IllegalStateException("Agent originate failed: " + jobUuid);
        }
        return new TransferResult(session.getCallId(), bLegUuid, jobUuid);
    }
}
