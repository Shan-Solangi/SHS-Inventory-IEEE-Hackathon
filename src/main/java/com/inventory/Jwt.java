package com.inventory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HS256 JSON Web Tokens with claims sub, iat, exp, role, owner_id (mirrors auth_service.py).
 * The signing secret comes only from the JWT_SECRET environment variable.
 */
final class Jwt {
    private Jwt() {}

    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();
    private static final String HEADER = ENC.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    static String secret() {
        String s = System.getenv("JWT_SECRET");
        if (s == null || s.isBlank()) throw new AppException("JWT_SECRET environment variable is required");
        return s;
    }

    static int minutes() {
        String raw = System.getenv().getOrDefault("JWT_EXPIRES_MINUTES", "60");
        try {
            int m = Integer.parseInt(raw.trim());
            if (m <= 0) throw new AppException("JWT_EXPIRES_MINUTES must be positive");
            return m;
        } catch (NumberFormatException e) {
            throw new AppException("JWT_EXPIRES_MINUTES must be an integer");
        }
    }

    static String issue(long userId, String role, long ownerId) {
        long now = System.currentTimeMillis() / 1000;
        String payload = "{\"sub\":\"" + userId + "\",\"iat\":" + now + ",\"exp\":" + (now + minutes() * 60L)
            + ",\"role\":\"" + role + "\",\"owner_id\":" + ownerId + "}";
        return sign(payload, secret());
    }

    /** Builds header.payload.signature for a JSON payload (also used by tests to forge tokens). */
    static String sign(String payloadJson, String secret) {
        String body = HEADER + "." + ENC.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        return body + "." + ENC.encodeToString(hmac(body, secret));
    }

    private static byte[] hmac(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            throw new AppException(e);
        }
    }

    /** Verifies signature, algorithm, expiry and required claims; returns the claims. */
    static Map<String, String> validate(String token) {
        if (token == null || token.isBlank()) throw new AppException("Missing token");
        String[] parts = token.split("\\.");
        if (parts.length != 3) throw new AppException("Invalid token");
        byte[] expected = hmac(parts[0] + "." + parts[1], secret());
        byte[] given;
        String header;
        String payload;
        try {
            given = DEC.decode(parts[2]);
            header = new String(DEC.decode(parts[0]), StandardCharsets.UTF_8);
            payload = new String(DEC.decode(parts[1]), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new AppException("Invalid token");
        }
        if (!MessageDigest.isEqual(expected, given)) throw new AppException("Invalid token");
        if (!header.replace(" ", "").contains("\"alg\":\"HS256\"")) throw new AppException("Invalid token");
        Map<String, String> claims = new LinkedHashMap<>();
        Matcher m = Pattern.compile("\"(\\w+)\"\\s*:\\s*(\"([^\"]*)\"|-?\\d+)").matcher(payload);
        while (m.find()) claims.put(m.group(1), m.group(3) != null ? m.group(3) : m.group(2));
        for (String c : new String[] {"sub", "iat", "exp", "role", "owner_id"}) {
            if (!claims.containsKey(c)) throw new AppException("Invalid token claims");
        }
        if (Long.parseLong(claims.get("exp")) <= System.currentTimeMillis() / 1000) throw new AppException("Token has expired");
        if (!claims.get("role").matches("admin|manager|staff")) throw new AppException("Invalid token claims");
        return claims;
    }
}
