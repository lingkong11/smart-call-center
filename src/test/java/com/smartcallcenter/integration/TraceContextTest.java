package com.smartcallcenter.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceContextTest {

    @AfterEach
    void clean() {
        TraceContext.clear();
    }

    @Test
    void currentGeneratesStable32HexIdentifier() {
        String traceId = TraceContext.current();
        assertEquals(32, traceId.length());
        assertTrue(traceId.matches("[0-9a-f]{32}"));
        assertEquals(traceId, TraceContext.current());
    }

    @Test
    void setBlankClearsAndWrapRestoresPreviousTrace() {
        TraceContext.set("trace-parent");
        AtomicReference<String> inside = new AtomicReference<>();
        TraceContext.wrap(() -> inside.set(TraceContext.current())).run();
        assertEquals("trace-parent", inside.get());
        assertEquals("trace-parent", TraceContext.current());

        TraceContext.set("   ");
        String regenerated = TraceContext.current();
        assertEquals(32, regenerated.length());
        TraceContext.clear();
        assertEquals(32, TraceContext.current().length());

        TraceContext.set("trace-outer");
        assertThrows(IllegalStateException.class, () -> TraceContext.wrap(() -> {
            assertEquals("trace-outer", TraceContext.current());
            throw new IllegalStateException("async failure");
        }).run());
        assertEquals("trace-outer", TraceContext.current());
    }
}
