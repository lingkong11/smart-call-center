package com.smartcallcenter.tenant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantServiceTest {

    @Mock
    private JdbcTemplate jdbc;

    @Test
    void sha256MatchesKnownDigest() {
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                TenantService.sha256("hello"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void blankApiKeyNeverQueries() {
        TenantService service = new TenantService(jdbc);
        assertNull(service.resolveTenantId(null));
        assertNull(service.resolveTenantId("  "));
        verifyNoInteractions(jdbc);
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesHashedApiKeyAndReturnsNullWhenMissing() {
        TenantService service = new TenantService(jdbc);
        String hash = TenantService.sha256("sk-private-key");
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Long>>any(), eq(hash)))
                .thenReturn(List.of(9L), List.of());

        assertEquals(9L, service.resolveTenantId("sk-private-key"));
        assertNull(service.resolveTenantId("sk-private-key"));
    }
}
