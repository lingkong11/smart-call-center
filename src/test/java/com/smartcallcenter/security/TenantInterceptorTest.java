package com.smartcallcenter.security;

import com.smartcallcenter.tenant.TenantService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TenantInterceptorTest {

    private final TenantService tenants = mock(TenantService.class);

    @Test
    void privateModeAllowsDefaultTenantAndBlocksSwitch() {
        TenantProperties properties = new TenantProperties();
        TenantInterceptor interceptor = new TenantInterceptor(properties, tenants);

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(request, response, new Object()));
        assertEquals(1L, TenantContext.get());
        interceptor.afterCompletion(request, response, new Object(), null);

        MockHttpServletRequest switchRequest = new MockHttpServletRequest();
        switchRequest.addHeader("X-Tenant-Id", "2");
        MockHttpServletResponse forbidden = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(switchRequest, forbidden, new Object()));
        assertEquals(403, forbidden.getStatus());
    }

    @Test
    void saasModeRequiresApiKeyAndRejectsTenantMismatch() {
        TenantProperties properties = new TenantProperties();
        properties.setMode("saas");
        when(tenants.resolveTenantId(null)).thenReturn(null);
        when(tenants.resolveTenantId("key-a")).thenReturn(11L);
        TenantInterceptor interceptor = new TenantInterceptor(properties, tenants);

        MockHttpServletResponse unauthorized = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(new MockHttpServletRequest(), unauthorized, new Object()));
        assertEquals(401, unauthorized.getStatus());

        MockHttpServletRequest valid = new MockHttpServletRequest();
        valid.addHeader("X-API-Key", "key-a");
        MockHttpServletResponse ok = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(valid, ok, new Object()));
        assertEquals(11L, TenantContext.get());
        interceptor.afterCompletion(valid, ok, new Object(), null);
        assertEquals(1L, TenantContext.get());

        MockHttpServletRequest mismatch = new MockHttpServletRequest();
        mismatch.addHeader("X-API-Key", "key-a");
        mismatch.addHeader("X-Tenant-Id", "12");
        MockHttpServletResponse forbidden = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(mismatch, forbidden, new Object()));
        assertEquals(403, forbidden.getStatus());
    }
}
