package com.bank.parity.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Makes two responses comparable: drops volatile paths, gives numbers one canonical form
 * (value-exact, scale-free, so 100.00 == 100 but 100.01 != 100), and replaces values captured
 * earlier in the scenario (generated ids) with their symbolic {@code ${name}}.
 */
public final class JsonNormalizer {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final List<PathPattern> ignored;
    private final List<Map.Entry<String, String>> captured;

    public JsonNormalizer(List<String> ignoredPaths, Map<String, String> capturedValues) {
        this.ignored = PathPattern.all(ignoredPaths);
        List<Map.Entry<String, String>> entries = new ArrayList<>();
        capturedValues.forEach((name, value) -> {
            if (value != null && !value.isEmpty()) {
                entries.add(Map.entry(name, value));
            }
        });
        entries.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getValue().length()).reversed()
                .thenComparing(Map.Entry::getKey));
        this.captured = entries;
    }

    public JsonNode normalize(JsonNode node) {
        if (node == null || node.isMissingNode()) {
            return NODES.nullNode();
        }
        return normalize(node, "$");
    }

    private JsonNode normalize(JsonNode node, String path) {
        if (node.isObject()) {
            ObjectNode out = NODES.objectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String child = path + "." + field.getKey();
                if (!isIgnored(child)) {
                    out.set(field.getKey(), normalize(field.getValue(), child));
                }
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = NODES.arrayNode();
            for (int i = 0; i < node.size(); i++) {
                String child = path + "[" + i + "]";
                if (!isIgnored(child)) {
                    out.add(normalize(node.get(i), child));
                }
            }
            return out;
        }
        if (node.isNumber()) {
            String symbolic = symbolicExact(node.asText());
            if (symbolic != null) {
                return NODES.textNode(symbolic);
            }
            return NODES.numberNode(node.decimalValue().stripTrailingZeros());
        }
        if (node.isTextual()) {
            return NODES.textNode(substitute(node.asText()));
        }
        return node.deepCopy();
    }

    private boolean isIgnored(String path) {
        for (PathPattern p : ignored) {
            if (p.matches(path)) {
                return true;
            }
        }
        return false;
    }

    private String symbolicExact(String text) {
        for (Map.Entry<String, String> e : captured) {
            if (e.getValue().equals(text)) {
                return "${" + e.getKey() + "}";
            }
        }
        return null;
    }

    private String substitute(String text) {
        String exact = symbolicExact(text);
        if (exact != null) {
            return exact;
        }
        String out = text;
        for (Map.Entry<String, String> e : captured) {
            // only substitute ids long enough to be unambiguous inside free text
            if (e.getValue().length() >= 4) {
                out = out.replace(e.getValue(), "${" + e.getKey() + "}");
            }
        }
        return out;
    }
}
