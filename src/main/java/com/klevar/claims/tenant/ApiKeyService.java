package com.klevar.claims.tenant;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Service
public class ApiKeyService {

    private static final int KEY_BYTES = 32;
    private static final String HASH_PREFIX = "sha256$";

    private final ClaimsRuntimeProperties properties;
    private final SecureRandom secureRandom;

    @Autowired
    public ApiKeyService(ClaimsRuntimeProperties properties) {
        this(properties, new SecureRandom());
    }

    ApiKeyService(ClaimsRuntimeProperties properties, SecureRandom secureRandom) {
        if (properties == null) {
            throw new IllegalArgumentException("properties is required");
        }
        if (secureRandom == null) {
            throw new IllegalArgumentException("secureRandom is required");
        }
        this.properties = properties;
        this.secureRandom = secureRandom;
    }

    public GeneratedApiKey generate() {
        byte[] keyBytes = new byte[KEY_BYTES];
        secureRandom.nextBytes(keyBytes);
        String rawKey = "rce_" + Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes);
        return new GeneratedApiKey(rawKey, hash(rawKey));
    }

    public String hash(String rawApiKey) {
        return hash(rawApiKey, properties.security().apiKeyPepper());
    }

    public boolean matches(String rawApiKey, String expectedHash) {
        if (!hasText(rawApiKey) || !hasText(expectedHash)) {
            return false;
        }
        byte[] actual = hash(rawApiKey).getBytes(StandardCharsets.UTF_8);
        byte[] expected = expectedHash.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(actual, expected);
    }

    public static String hash(String rawApiKey, String pepper) {
        if (!hasText(rawApiKey)) {
            throw new IllegalArgumentException("rawApiKey is required");
        }
        if (!hasText(pepper)) {
            throw new IllegalArgumentException("pepper is required");
        }
        byte[] digest = sha256((pepper + ":" + rawApiKey).getBytes(StandardCharsets.UTF_8));
        return HASH_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 digest is unavailable", ex);
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
