package com.smartcallcenter.call;

/** Extensible seam for transferring an active A-leg to a human agent. */
public interface TransferStrategy {

    TransferResult transfer(CallSession session, String agentExtension);

    record TransferResult(String aLegUuid, String bLegUuid, String jobUuid) {
    }
}
