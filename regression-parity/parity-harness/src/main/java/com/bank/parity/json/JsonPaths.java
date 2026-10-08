package com.bank.parity.json;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Minimal reader for dotted paths with array indexes: {@code $.loan.installments[0].amount}. */
public final class JsonPaths {

    private static final Pattern SEGMENT = Pattern.compile("\\.([^.\\[]+)|\\[(\\d+)\\]");

    private JsonPaths() {
    }

    public static Optional<JsonNode> read(JsonNode root, String path) {
        if (root == null || path == null || !path.startsWith("$")) {
            return Optional.empty();
        }
        JsonNode current = root;
        Matcher m = SEGMENT.matcher(path);
        int expected = 1;
        while (m.find()) {
            if (m.start() != expected) {
                throw new IllegalArgumentException("bad path: " + path);
            }
            expected = m.end();
            current = m.group(1) != null ? current.get(m.group(1)) : current.get(Integer.parseInt(m.group(2)));
            if (current == null || current.isMissingNode()) {
                return Optional.empty();
            }
        }
        if (expected != path.length()) {
            throw new IllegalArgumentException("bad path: " + path);
        }
        return Optional.of(current);
    }
}
