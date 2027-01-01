package com.smartcallcenter.trunk;

import java.util.Map;

/** Pluggable line adapter: the call core depends only on this contract. */
public interface TrunkProvider {

    TrunkType type();

    String buildOriginate(String callId, String callee, String aiExtension, Map<String, String> variables);

    String resolveInboundRoute(Map<String, String> headers);

    int maxConcurrency();
}
