package com.smartcallcenter.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;

/** Removes credentials and PII before any external-call detail is persisted. */
public final class Sanitizer {

    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d{9})(?!\\d)");
    private static final Pattern SECRET_KV = Pattern.compile(
            "(?i)(\"?(?:api_key|authorization|token|secret|password)\"?\\s*[:=]\\s*\"?)([^\",\\s&}]+)");
    private static final Pattern BEARER = Pattern.compile("(?i)(Bearer\\s+)[A-Za-z0-9._-]+");

    private Sanitizer() {
    }

    public static String maskText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String result = PHONE.matcher(text).replaceAll(match -> {
            String phone = match.group(1);
            return phone.substring(0, 3) + "****" + phone.substring(7);
        });
        result = BEARER.matcher(result).replaceAll("$1****");
        return SECRET_KV.matcher(result).replaceAll("$1****");
    }

    public static String maskEndpoint(String endpoint) {
        if (endpoint == null || endpoint.isEmpty()) {
            return "";
        }
        String masked = endpoint.replaceAll("(?i)([?&](?:api_key|key|token|access_token|secret)=)[^&]*", "$1****");
        return maskText(masked);
    }

    /** Stores only payload length and a 16-hex-character digest, never the raw body. */
    public static String digest(String body) {
        if (body == null) {
            return "len=0,sha=empty";
        }
        return "len=" + body.length() + ",sha=" + sha256(body).substring(0, 16);
    }

    public static String sha256(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
