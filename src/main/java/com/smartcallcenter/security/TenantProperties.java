package com.smartcallcenter.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "callcenter.tenant")
public class TenantProperties {

    /** Supported modes: fixed single-tenant deployment and multi-tenant API-key deployment. */
    private String mode = "private";
    private long defaultTenantId = 1L;
    private boolean allowAnonymousDefault = true;
    private String apiKeyHeader = "X-API-Key";
    private String tenantHeader = "X-Tenant-Id";

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public long getDefaultTenantId() { return defaultTenantId; }
    public void setDefaultTenantId(long defaultTenantId) { this.defaultTenantId = defaultTenantId; }
    public boolean isAllowAnonymousDefault() { return allowAnonymousDefault; }
    public void setAllowAnonymousDefault(boolean allowAnonymousDefault) { this.allowAnonymousDefault = allowAnonymousDefault; }
    public String getApiKeyHeader() { return apiKeyHeader; }
    public void setApiKeyHeader(String apiKeyHeader) { this.apiKeyHeader = apiKeyHeader; }
    public String getTenantHeader() { return tenantHeader; }
    public void setTenantHeader(String tenantHeader) { this.tenantHeader = tenantHeader; }

    public boolean isSaas() {
        return "saas".equalsIgnoreCase(mode);
    }
}
