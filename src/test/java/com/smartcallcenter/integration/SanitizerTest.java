package com.smartcallcenter.integration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SanitizerTest {

    @Test
    void masksPhoneAndCredentialsInText() {
        String masked = Sanitizer.maskText("Authorization: Bearer sk-secret-123, phone 13812345678, api_key=abcd");
        assertFalse(masked.contains("13812345678"));
        assertFalse(masked.contains("sk-secret-123"));
        assertFalse(masked.contains("abcd"));
        assertTrue(masked.contains("138****5678"));
    }

    @Test
    void masksEndpointQueryAndDigestsBodyWithoutRawContent() {
        String endpoint = Sanitizer.maskEndpoint("https://api.example.com/v1/chat?api_key=sk-abc&model=qwen");
        assertFalse(endpoint.contains("sk-abc"));
        assertTrue(endpoint.contains("model=qwen"));

        String digest = Sanitizer.digest("{\"prompt\":\"手机号13812345678\"}");
        assertTrue(digest.startsWith("len="));
        assertFalse(digest.contains("13812345678"));
        assertEquals("len=0,sha=empty", Sanitizer.digest(null));
    }
}
