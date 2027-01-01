package com.smartcallcenter.trunk;

import com.smartcallcenter.config.CallcenterProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalExtensionProviderTest {

    private final LocalExtensionProvider provider = new LocalExtensionProvider(new CallcenterProperties());

    @Test
    void buildsLocalOriginateAndResolvesInboundRoute() {
        String args = provider.buildOriginate("call-1", "1001", "1000", Map.of("voice", "default"));
        assertTrue(args.contains("origination_uuid=call-1"));
        assertTrue(args.contains("}user/1001 1000 XML default"));
        assertEquals("1000", provider.resolveInboundRoute(Map.of("Caller-Destination-Number", "1000")));
        assertEquals(TrunkType.LOCAL_EXTENSION, provider.type());
        assertEquals(10, provider.maxConcurrency());
    }
}
