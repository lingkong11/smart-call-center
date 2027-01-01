package com.smartcallcenter.integration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ThirdPartyInvokerTest {

    @Autowired
    private ThirdPartyInvoker invoker;

    @Autowired
    private AsyncLogSink sink;

    @Autowired
    private ThirdPartyCallLogMapper mapper;

    @Test
    void successfulCallWritesSanitizedLogWithTraceId() throws Exception {
        String result = invoker.invokeWithCallId("log-call-1", "bailian", "embeddings",
                "https://dashscope.example.com/v1/embeddings?api_key=sk-topsecret",
                "{\"text\":\"13812345678\"}",
                () -> "ok");
        assertEquals("ok", result);
        sink.flush();

        List<ThirdPartyCallLog> rows = mapper.selectList(null);
        ThirdPartyCallLog row = rows.stream()
                .filter(item -> "log-call-1".equals(item.getCallId())).findFirst().orElseThrow();
        assertEquals("SUCCESS", row.getStatus());
        assertEquals("bailian", row.getProvider());
        assertFalse(row.getEndpointMasked().contains("sk-topsecret"));
        assertFalse(row.getRequestDigest().contains("13812345678"));
        assertTrue(row.getTraceId().length() >= 16);
    }

    @Test
    void failedCallRecordsMaskedErrorAndRethrows() {
        assertThrows(IllegalStateException.class, () -> invoker.invoke("bailian", "chat",
                "https://api.example.com/chat", "{}", () -> {
                    throw new IllegalStateException("Authorization Bearer sk-leak phone 13812345678");
                }));
        sink.flush();

        ThirdPartyCallLog row = mapper.selectList(null).stream()
                .filter(item -> "ERROR".equals(item.getStatus())
                        && item.getErrorMessageMasked() != null
                        && item.getErrorMessageMasked().contains("138****5678"))
                .findFirst().orElseThrow();
        assertFalse(row.getErrorMessageMasked().contains("sk-leak"));
    }

    @Test
    void recordPersistsExplicitStatusAndClampsNegativeLatency() {
        invoker.record("embedding", "embeddings", "https://api.example.com/v1/embeddings?api_key=sk-hidden",
                "{}", "DEGRADED", "TIMEOUT", "Bearer sk-leak 13812345678", -5);
        sink.flush();

        ThirdPartyCallLog row = mapper.selectList(null).stream()
                .filter(item -> "DEGRADED".equals(item.getStatus())).findFirst().orElseThrow();
        assertEquals("TIMEOUT", row.getErrorCode());
        assertEquals(0, row.getLatencyMs());
        assertFalse(row.getEndpointMasked().contains("sk-hidden"));
        assertFalse(row.getErrorMessageMasked().contains("sk-leak"));
        assertTrue(row.getErrorMessageMasked().contains("138****5678"));
    }
}
