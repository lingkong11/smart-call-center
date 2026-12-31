package com.smartcallcenter.fs;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EslCommandTest {

    private static final String UUID = "8cf9eb-1234-5678-9abc-def012345678";

    @Test
    void binaryStartContainsAllTenTokensExpectedByHoyinli26Fork() {
        String cmd = EslCommand.audioForkStart(UUID, "ws://app:8080/audio", UUID, true, 8000);
        String[] tokens = cmd.split(" ");
        assertEquals(10, tokens.length);
        assertEquals(UUID, tokens[0]);
        assertEquals("start", tokens[1]);
        assertEquals("ws://app:8080/audio", tokens[2]);
        assertEquals("mono", tokens[3]);
        assertEquals("8k", tokens[4]);
        assertEquals("audio_fork", tokens[5]);
        assertEquals("{\"callId\":\"" + UUID + "\"}", tokens[6]);
        assertEquals("true", tokens[7]);
        assertEquals("true", tokens[8]);
        assertEquals("8000", tokens[9]);
    }

    @Test
    void jsonStartUsesDrachtioFiveArgumentForm() {
        String cmd = EslCommand.audioForkStart(UUID, "ws://app:8080/audio/" + UUID, UUID, false, 8000);
        assertEquals(7, cmd.split(" ").length);
        assertTrue(cmd.endsWith("audio_fork {\"callId\":\"" + UUID + "\"}"));
    }

    @Test
    void metadataIsJsonEscapedAndNeverContainsWhitespace() {
        String cmd = EslCommand.audioForkStart(UUID, "ws://app:8080/audio", "call\"with\nnewline", true, 8000);
        assertFalse(cmd.contains("\n"));
        assertTrue(cmd.contains("\\\""));
        assertTrue(cmd.contains("\\n"));
    }

    @Test
    void stopAndStopPlayTargetTheSameBugName() {
        assertEquals(UUID + " stop audio_fork", EslCommand.audioForkStop(UUID));
        assertEquals(UUID + " stop_play audio_fork", EslCommand.audioForkStopPlay(UUID));
        assertEquals(UUID + " hangup", EslCommand.hangup(UUID));
    }

    @Test
    void originateSetsOriginationUuidAndRoutesToAiExtension() {
        String cmd = EslCommand.originate(UUID, "1001", "1000", Map.of("voice", "default"));
        assertTrue(cmd.startsWith("{origination_uuid=" + UUID + ",call_id=" + UUID + ",hangup_after_bridge=false"));
        assertTrue(cmd.endsWith("}user/1001 1000 XML default"));
    }

    @Test
    void originateAgentSetsBridgeToAndKeepsALegAlive() {
        String bLeg = "b-leg-uuid";
        String cmd = EslCommand.originateAgent("1002", bLeg, UUID, Map.of("voice", "default"));
        assertTrue(cmd.startsWith("{origination_uuid=" + bLeg + ",bridge_to=" + UUID
                + ",hangup_after_bridge=false"), cmd);
        assertTrue(cmd.endsWith("}user/1002 1000 XML default"), cmd);
    }

    @Test
    void bridgeConnectsBothLegs() {
        assertEquals("uuid_bridge " + UUID + " b-leg-uuid", EslCommand.bridge(UUID, "b-leg-uuid"));
    }

    @Test
    void nullVariablesAndControlCharsAreEscaped() {
        assertTrue(EslCommand.originate(UUID, "1001", "1000", null)
                .contains("hangup_after_bridge=false"));
        String cmd = EslCommand.audioForkStart(UUID, "ws://app:8080/audio", "call\t\u0001", true, 8000);
        assertFalse(cmd.contains("\t"));
        assertTrue(cmd.contains("\\u0001"));
        assertThrows(IllegalArgumentException.class, () -> EslCommand.bridge(UUID, "bad uuid"));
    }

    @Test
    void originatesEscapeCommasAndAllowNullVariableValues() {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("voice", "a,b");
        vars.put("empty", null);
        String outbound = EslCommand.originate(UUID, "1001", "1000", vars);
        assertTrue(outbound.contains("voice=a\\,b"), outbound);
        assertTrue(outbound.contains(",empty="), outbound);
        String agent = EslCommand.originateAgent("1002", "b-leg", UUID, vars);
        assertTrue(agent.contains("voice=a\\,b"), agent);
        assertTrue(agent.contains(",empty="), agent);
    }

    @Test
    void rejectsWhitespaceInTokens() {
        assertThrows(IllegalArgumentException.class,
                () -> EslCommand.audioForkStart("bad uuid", "ws://app:8080/audio", UUID, true, 8000));
    }
}
