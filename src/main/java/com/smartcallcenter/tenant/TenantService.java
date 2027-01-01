package com.smartcallcenter.tenant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/** Resolves tenant identity from an API key; tenant tables are excluded from row-level filtering. */
@Service
public class TenantService {

    private final JdbcTemplate jdbc;

    public TenantService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Long resolveTenantId(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            return null;
        }
        List<Long> matches = jdbc.query(
                "SELECT tenant_id FROM tenant_user WHERE api_key_hash = ? AND active = TRUE",
                (rs, rowNum) -> rs.getLong(1), sha256(apiKey));
        return matches.isEmpty() ? null : matches.get(0);
    }

    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
