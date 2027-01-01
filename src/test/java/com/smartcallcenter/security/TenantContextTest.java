package com.smartcallcenter.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TenantContextTest {

    @AfterEach
    void clear() {
        TenantContext.clear();
        TenantContext.setDefaultTenantId(1L);
    }

    @Test
    void defaultsAndExplicitTenantAreResolved() {
        assertEquals(1L, TenantContext.get());
        assertFalse(TenantContext.isExplicit());
        TenantContext.set(7L);
        assertEquals(7L, TenantContext.get());
        assertTrue(TenantContext.isExplicit());
        TenantContext.clear();
        assertEquals(1L, TenantContext.get());
    }

    @Test
    void wrapPropagatesTenantToAsyncTaskAndRestoresCaller() {
        TenantContext.set(9L);
        AtomicLong observed = new AtomicLong();
        TenantContext.wrap(() -> observed.set(TenantContext.get())).run();
        assertEquals(9L, observed.get());
        assertEquals(9L, TenantContext.get());

        TenantContext.clear();
        AtomicLong background = new AtomicLong();
        TenantContext.wrap(() -> background.set(TenantContext.get())).run();
        assertEquals(1L, background.get());
        assertFalse(TenantContext.isExplicit());
    }
}
