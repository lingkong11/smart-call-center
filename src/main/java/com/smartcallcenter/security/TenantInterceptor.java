package com.smartcallcenter.security;

import com.smartcallcenter.tenant.TenantService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** Writes TenantContext before business logic and clears it after the request completes. */
@Component
public class TenantInterceptor implements HandlerInterceptor {

    private final TenantProperties properties;
    private final TenantService tenants;

    public TenantInterceptor(TenantProperties properties, TenantService tenants) {
        this.properties = properties;
        this.tenants = tenants;
        TenantContext.setDefaultTenantId(properties.getDefaultTenantId());
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (properties.isSaas()) {
            Long tenantId = tenants.resolveTenantId(request.getHeader(properties.getApiKeyHeader()));
            if (tenantId == null) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return false;
            }
            String requested = request.getHeader(properties.getTenantHeader());
            if (requested != null && !requested.isBlank() && !String.valueOf(tenantId).equals(requested.trim())) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                return false;
            }
            TenantContext.set(tenantId);
            return true;
        }
        String requested = request.getHeader(properties.getTenantHeader());
        if (requested != null && !requested.isBlank()
                && !String.valueOf(properties.getDefaultTenantId()).equals(requested.trim())) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }
        if (properties.isAllowAnonymousDefault() || tenants.resolveTenantId(request.getHeader(properties.getApiKeyHeader())) != null) {
            TenantContext.set(properties.getDefaultTenantId());
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        TenantContext.clear();
    }
}
