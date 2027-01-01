package com.smartcallcenter.knowledge;

import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PgVectorSearchTest {

    @Mock
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        TenantContext.set(7L);
    }

    @AfterEach
    void clean() {
        TenantContext.clear();
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchBindsTenantFromContextAndSetsEfSearch() {
        PgVectorSearch search = new PgVectorSearch(jdbc);
        Hit expected = new Hit("11", "3", "退换货政策", 0.91, "PG", java.util.Map.of());
        when(jdbc.query(eq(PgVectorSearch.SQL), any(RowMapper.class),
                eq("[0.1,0.2]"), eq(7L), eq("[0.1,0.2]"), eq(5)))
                .thenReturn(List.of(expected));

        List<Hit> hits = search.search("[0.1,0.2]", 5);

        verify(jdbc).execute(PgVectorSearch.SET_EF_SEARCH);
        assertEquals(40, PgVectorSearch.EF_SEARCH);
        assertTrue(PgVectorSearch.SQL.contains("c.tenant_id = ?"));
        assertEquals(1, hits.size());
        assertEquals("11", hits.get(0).chunkId());
        assertEquals("PG", hits.get(0).source());
        assertEquals(0.91, hits.get(0).score());
    }
}
