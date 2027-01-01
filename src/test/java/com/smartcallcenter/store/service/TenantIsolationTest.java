package com.smartcallcenter.store.service;

import com.smartcallcenter.security.TenantContext;
import com.smartcallcenter.store.entity.CallRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class TenantIsolationTest {

    @Autowired
    private CallRecordService service;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seedSecondTenant() {
        jdbc.update("MERGE INTO tenant (id, code, name, mode, active, created_at) KEY(id) VALUES (2, 't2', '租户二', 'saas', TRUE, CURRENT_TIMESTAMP)");
    }

    @Test
    void tenantIdIsInjectedOnWriteAndEnforcedOnRead() {
        CallRecord first = new CallRecord();
        first.setId("isolation-call-t1");
        first.setDirection("inbound");
        first.setState("CREATED");
        first.setStatus("ACTIVE");
        TenantContext.set(1L);
        service.createCall(first);
        service.saveConfig(Map.of("isolation_key", "租户一值"));

        TenantContext.set(2L);
        try {
            CallRecord second = new CallRecord();
            second.setId("isolation-call-t2");
            second.setDirection("outbound");
            second.setState("CREATED");
            second.setStatus("ACTIVE");
            service.createCall(second);
            service.saveConfig(Map.of("isolation_key", "租户二值"));

            assertNull(service.getCall("isolation-call-t1"));
            assertEquals("租户二值", service.getConfig(false).get("isolation_key"));
            assertEquals(1, service.listCalls(null, 1, 20).getRecords().stream()
                    .filter(item -> "isolation-call-t2".equals(item.getId())).count());
        } finally {
            TenantContext.clear();
        }

        assertNull(service.getCall("isolation-call-t2"));
        assertEquals("租户一值", service.getConfig(false).get("isolation_key"));
        assertEquals(2, jdbc.queryForObject(
                "SELECT tenant_id FROM calls WHERE id = 'isolation-call-t2'", Integer.class));
    }
}
