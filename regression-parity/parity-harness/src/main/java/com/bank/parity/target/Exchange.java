package com.bank.parity.target;

import com.fasterxml.jackson.databind.JsonNode;

/** Outcome of one call against one target. */
public record Exchange(boolean runnable, String notRunnableReason, int status, JsonNode body, String transportError) {

    public static Exchange of(int status, JsonNode body) {
        return new Exchange(true, null, status, body, null);
    }

    public static Exchange notRunnable(String reason) {
        return new Exchange(false, reason, 0, null, null);
    }

    public static Exchange transportError(String error) {
        return new Exchange(true, null, 0, null, error);
    }
}
