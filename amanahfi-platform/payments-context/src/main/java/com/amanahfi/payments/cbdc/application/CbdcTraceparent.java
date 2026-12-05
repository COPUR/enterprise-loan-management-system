package com.amanahfi.payments.cbdc.application;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;

public final class CbdcTraceparent {

    private static final Pattern W3C = Pattern.compile("^[0-9a-f]{2}-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private CbdcTraceparent() {
    }

    public static String resolveOrGenerate(String inbound) {
        if (inbound != null && W3C.matcher(inbound.trim()).matches()) {
            return inbound.trim();
        }
        byte[] trace = randomNonZero(16);
        byte[] span = randomNonZero(8);
        HexFormat hex = HexFormat.of();
        return "00-" + hex.formatHex(trace) + "-" + hex.formatHex(span) + "-01";
    }

    private static byte[] randomNonZero(int size) {
        byte[] bytes = new byte[size];
        do {
            RANDOM.nextBytes(bytes);
        } while (isAllZero(bytes));
        return bytes;
    }

    private static boolean isAllZero(byte[] bytes) {
        for (byte b : bytes) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }
}
