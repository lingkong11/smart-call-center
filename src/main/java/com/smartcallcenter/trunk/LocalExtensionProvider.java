package com.smartcallcenter.trunk;

import com.smartcallcenter.config.CallcenterProperties;
import com.smartcallcenter.fs.EslCommand;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Default zero-license provider using local FreeSWITCH extensions 1001/1002. */
@Component
public class LocalExtensionProvider implements TrunkProvider {

    private final CallcenterProperties properties;

    public LocalExtensionProvider(CallcenterProperties properties) {
        this.properties = properties;
    }

    @Override
    public TrunkType type() {
        return TrunkType.LOCAL_EXTENSION;
    }

    @Override
    public String buildOriginate(String callId, String callee, String aiExtension, Map<String, String> variables) {
        return EslCommand.originate(callId, callee, aiExtension, variables);
    }

    @Override
    public String resolveInboundRoute(Map<String, String> headers) {
        return headers == null ? "" : headers.getOrDefault("Caller-Destination-Number", "");
    }

    @Override
    public int maxConcurrency() {
        return properties.getCall().getMaxConcurrentCalls();
    }
}
