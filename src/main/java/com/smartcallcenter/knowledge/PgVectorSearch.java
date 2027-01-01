package com.smartcallcenter.knowledge;

import com.smartcallcenter.knowledge.api.RetrievalContract.Hit;
import com.smartcallcenter.security.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** pgvector HNSW cosine recall; tenant_id is bound from TenantContext, never from caller input. */
@Component
public class PgVectorSearch {

    public static final int EF_SEARCH = 40;
    public static final String SET_EF_SEARCH = "SET LOCAL hnsw.ef_search = " + EF_SEARCH;
    public static final String SQL = """
            SELECT c.id, c.doc_id, c.content, 1 - (c.embedding <=> ?::vector) AS score
            FROM knowledge_chunk c
            JOIN knowledge_doc d ON d.id = c.doc_id AND d.tenant_id = c.tenant_id
            WHERE c.tenant_id = ? AND d.status = 'ACTIVE'
            ORDER BY c.embedding <=> ?::vector
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;

    public PgVectorSearch(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Hit> search(String queryVectorLiteral, int limit) {
        long tenantId = TenantContext.get();
        jdbc.execute(SET_EF_SEARCH);
        return jdbc.query(SQL, (rs, rowNum) -> new Hit(
                String.valueOf(rs.getLong("id")),
                String.valueOf(rs.getLong("doc_id")),
                rs.getString("content"),
                rs.getDouble("score"),
                "PG",
                Map.of()), queryVectorLiteral, tenantId, queryVectorLiteral, limit);
    }
}
