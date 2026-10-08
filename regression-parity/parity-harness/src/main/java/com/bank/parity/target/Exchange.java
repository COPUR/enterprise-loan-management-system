package com.bank.parity.target;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Outcome of one call against one target. */
public record Exchange(boolean runnable, String notRunnableReason, int status, JsonNode body, String transportError,
                       Map<String, List<String>> headers) {

    public Exchange {
        headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    public Exchange(boolean runnable, String notRunnableReason, int status, JsonNode body, String transportError) {
        this(runnable, notRunnableReason, status, body, transportError, Map.of());
    }

    public static Exchange of(int status, JsonNode body) {
        return new Exchange(true, null, status, body, null, Map.of());
    }

    public static Exchange of(int status, JsonNode body, Map<String, List<String>> headers) {
        return new Exchange(true, null, status, body, null, headers);
    }

    public static Exchange notRunnable(String reason) {
        return new Exchange(false, reason, 0, null, null, Map.of());
    }

    public static Exchange transportError(String error) {
        return new Exchange(true, null, 0, null, error, Map.of());
    }

    /** First value of a response header, matched case-insensitively. */
    public Optional<String> header(String name) {
        return headers.entrySet().stream()
                .filter(e -> e.getKey() != null && e.getKey().equalsIgnoreCase(name))
                .flatMap(e -> e.getValue().stream())
                .findFirst();
    }
}
