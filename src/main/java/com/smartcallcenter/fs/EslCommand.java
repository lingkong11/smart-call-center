package com.smartcallcenter.fs;

import java.util.Map;

/**
 * Pure builders for FreeSWITCH ESL API command arguments.
 * Kept side-effect free so command syntax can be unit tested without a live FreeSWITCH.
 */
public final class EslCommand {

    public static final String BUG_NAME = "audio_fork";

    private EslCommand() {
    }

    /**
     * Builds the argument for {@code uuid_audio_fork <uuid> start ...}.
     *
     * <p>hoyinli26's fork requires all 10 tokens when bidirectional streaming is enabled:
     * {@code <uuid> start <ws-url> <mix> <rate> <bugname> <metadata> <bidir> <binary> <in-rate>}.
     * Metadata must not contain spaces because FreeSWITCH splits on spaces.
     */
    public static String audioForkStart(String uuid, String wsUrl, String callId, boolean binary, int sampleRate) {
        requireToken(uuid, "uuid");
        requireToken(wsUrl, "wsUrl");
        String metadata = "{\"callId\":\"" + escapeJson(callId) + "\"}";
        if (binary) {
            return uuid + " start " + wsUrl + " mono 8k " + BUG_NAME + " " + metadata
                    + " true true " + sampleRate;
        }
        return uuid + " start " + wsUrl + " mono 8k " + BUG_NAME + " " + metadata;
    }

    public static String audioForkStop(String uuid) {
        return requireToken(uuid, "uuid") + " stop " + BUG_NAME;
    }

    public static String audioForkStopPlay(String uuid) {
        return requireToken(uuid, "uuid") + " stop_play " + BUG_NAME;
    }

    public static String hangup(String uuid) {
        return requireToken(uuid, "uuid") + " hangup";
    }

    /** Originate an outbound leg and hand it to dialplan extension 1000 once answered. */
    public static String originate(String callId, String callee, String aiExtension, Map<String, String> variables) {
        requireToken(callId, "callId");
        requireToken(callee, "callee");
        requireToken(aiExtension, "aiExtension");
        StringBuilder vars = new StringBuilder();
        vars.append("origination_uuid=").append(callId)
                .append(",call_id=").append(callId)
                .append(",hangup_after_bridge=false");
        if (variables != null) {
            for (Map.Entry<String, String> entry : variables.entrySet()) {
                String key = requireToken(entry.getKey(), "variable key");
                String value = entry.getValue() == null ? "" : entry.getValue().replace(",", "\\,");
                vars.append(',').append(key).append('=').append(value);
            }
        }
        return "{" + vars + "}user/" + callee + " " + aiExtension + " XML default";
    }

    /** Originates an agent B-leg carrying bridge_to so CHANNEL_ANSWER can be routed back to the A-leg. */
    public static String originateAgent(String agentExtension, String bLegUuid, String aLegUuid,
                                        Map<String, String> variables) {
        requireToken(agentExtension, "agentExtension");
        requireToken(bLegUuid, "bLegUuid");
        requireToken(aLegUuid, "aLegUuid");
        StringBuilder vars = new StringBuilder()
                .append("origination_uuid=").append(bLegUuid)
                .append(",bridge_to=").append(aLegUuid)
                .append(",hangup_after_bridge=false");
        if (variables != null) {
            for (Map.Entry<String, String> entry : variables.entrySet()) {
                vars.append(',').append(requireToken(entry.getKey(), "variable key"))
                        .append('=').append(entry.getValue() == null ? "" : entry.getValue().replace(",", "\\,"));
            }
        }
        return "{" + vars + "}user/" + agentExtension + " " + "1000 XML default";
    }

    public static String bridge(String aLegUuid, String bLegUuid) {
        return "uuid_bridge " + requireToken(aLegUuid, "aLegUuid") + " " + requireToken(bLegUuid, "bLegUuid");
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static String requireToken(String value, String name) {
        if (value == null || value.isBlank() || value.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException(name + " must be a non-blank token without whitespace: " + value);
        }
        return value;
    }
}
