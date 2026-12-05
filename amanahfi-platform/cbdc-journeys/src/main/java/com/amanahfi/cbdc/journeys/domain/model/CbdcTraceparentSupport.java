package com.amanahfi.cbdc.journeys.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;

public final class CbdcTraceparentSupport {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern TRACEPARENT_PATTERN =
            Pattern.compile("^00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}$");

    private CbdcTraceparentSupport() {
    }

    public static String normalizeOrGenerate(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return generate();
        }
        String trimmed = candidate.trim();
        if (!TRACEPARENT_PATTERN.matcher(trimmed).matches()) {
            throw new CbdcJourneyException(400, "invalid_traceparent", "Invalid W3C traceparent header");
        }
        return trimmed;
    }

    public static String generate() {
        byte[] traceBytes = new byte[16];
        do {
            SECURE_RANDOM.nextBytes(traceBytes);
        } while (allZero(traceBytes));

        byte[] spanBytes = new byte[8];
        do {
            SECURE_RANDOM.nextBytes(spanBytes);
        } while (allZero(spanBytes));

        HexFormat hex = HexFormat.of();
        return "00-" + hex.formatHex(traceBytes) + "-" + hex.formatHex(spanBytes) + "-01";
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static boolean allZero(byte[] bytes) {
        for (byte b : bytes) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }
}
