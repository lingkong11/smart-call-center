package com.smartcallcenter.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class AsyncLogSinkFallbackTest {

    @Mock
    private ThirdPartyCallLogMapper mapper;

    @Test
    void emptyFlushReturnsZeroAndDatabaseErrorFallsBackToLocalFile() throws Exception {
        AsyncLogSink sink = new AsyncLogSink(mapper);
        sink.shutdown();
        try {
            assertEquals(0, sink.flush());

            ThirdPartyCallLog entry = new ThirdPartyCallLog();
            entry.setProvider("embedding");
            entry.setApi("embeddings");
            entry.setTraceId("trace-fallback");
            entry.setStatus("ERROR");
            entry.setErrorMessageMasked("phone 13812345678");
            doThrow(new IllegalStateException("db down")).when(mapper).insert(any(ThirdPartyCallLog.class));
            sink.enqueue(entry);

            assertEquals(0, sink.flush());
            Path fallback = Path.of("logs", "third-party-fallback.ndjson");
            assertTrue(Files.exists(fallback));
            String content = Files.readString(fallback);
            assertTrue(content.contains("db_error|embedding|embeddings|trace-fallback|ERROR|"));
            assertTrue(content.contains("138****5678"));
            assertFalse(content.contains("13812345678"));
        } finally {
            Files.deleteIfExists(Path.of("logs", "third-party-fallback.ndjson"));
        }
    }
}
