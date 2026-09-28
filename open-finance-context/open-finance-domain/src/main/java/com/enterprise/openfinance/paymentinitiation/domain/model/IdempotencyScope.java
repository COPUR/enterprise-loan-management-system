package com.enterprise.openfinance.paymentinitiation.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * The (tppId, idempotencyKey) tuple that scopes one payment command.
 *
 * <p>{@link #canonicalKey()} prefixes the tppId length, so the encoding is injective:
 * ("a:b", "c") and ("a", "b:c") never share an advisory lock, a cache entry or a funds
 * reservation. Both parts are trimmed exactly as {@link PaymentTransaction} trims them, so the
 * scope and the stored payment row always name the same binding.
 */
public record IdempotencyScope(String tppId, String idempotencyKey) {

    public IdempotencyScope {
        if (isBlank(tppId)) {
            throw new IllegalArgumentException("tppId is required");
        }
        if (isBlank(idempotencyKey)) {
            throw new IllegalArgumentException("idempotencyKey is required");
        }
        tppId = tppId.trim();
        idempotencyKey = idempotencyKey.trim();
    }

    public String canonicalKey() {
        return tppId.length() + ":" + tppId + ":" + idempotencyKey;
    }

    /** SHA-256 of {@link #canonicalKey()}, so raw TPP and key values never appear in key names. */
    public String sha256Hex() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonicalKey().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
