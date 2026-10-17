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
 * Makes two responses comparable: drops volatile paths, keeps numbers exact including their scale
 * (ADR-029 section 2.3: 100.00, 100.0 and 100 all differ), and replaces values captured
 * earlier in the scenario (generated ids) with their symbolic {@code ${name}}.
 */
public final class JsonNormalizer {

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private static final String PRESENT = "<present>";

    private final List<PathPattern> ignored;
    private final List<PathPattern> masked;
    private final List<PathPattern> unordered;
    private final List<Map.Entry<String, String>> captured;

    public JsonNormalizer(List<String> ignoredPaths, Map<String, String> capturedValues) {
        this(ignoredPaths, List.of(), capturedValues);
    }

    /**
     * @param maskedPaths values that legitimately differ per run (generated ids, timestamps) but whose
     *                    presence matters: any non-null value becomes {@code <present>}
     */
    public JsonNormalizer(List<String> ignoredPaths, List<String> maskedPaths, Map<String, String> capturedValues) {
        this(ignoredPaths, maskedPaths, List.of(), capturedValues);
    }

    /**
     * @param unorderedPaths arrays whose order carries no meaning (e.g. consent scopes): their normalised
     *                       elements are sorted, so they compare as multisets
     */
    public JsonNormalizer(List<String> ignoredPaths, List<String> maskedPaths, List<String> unorderedPaths,
                          Map<String, String> capturedValues) {
        this.ignored = PathPattern.all(ignoredPaths);
        this.masked = PathPattern.all(maskedPaths);
        this.unordered = PathPattern.all(unorderedPaths);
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

    /**
     * The scalar values {@code body} answers at the masked paths (generated ids, event times), keyed
     * {@code answered:<path>}: what a side may legitimately cite elsewhere, such as an event key, without a
     * capture. Fed to a normaliser as captured values, both sides' citations of their own answer compare as the
     * same placeholder, as a captured id compares as {@code ${loanId}}.
     */
    public Map<String, String> answeredAtMaskedPaths(JsonNode body) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        if (body != null && !body.isMissingNode()) {
            collectMasked(body, "$", out);
        }
        return out;
    }

    private void collectMasked(JsonNode node, String path, Map<String, String> out) {
        if (node.isValueNode() && !node.isNull() && matchesAny(masked, path)) {
            out.put("answered:" + path, node.asText());
            return;
        }
        if (node.isObject()) {
            node.fields().forEachRemaining(f -> collectMasked(f.getValue(), path + "." + f.getKey(), out));
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collectMasked(node.get(i), path + "[" + i + "]", out);
            }
        }
    }

    private JsonNode normalize(JsonNode node, String path) {
        if (!node.isNull() && matchesAny(masked, path)) {
            return NODES.textNode(PRESENT);
        }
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
            if (matchesAny(unordered, path)) {
                List<JsonNode> elements = new ArrayList<>();
                out.forEach(elements::add);
                elements.sort(Comparator.comparing(JsonNode::toString));
                ArrayNode sorted = NODES.arrayNode();
                elements.forEach(sorted::add);
                return sorted;
            }
            return out;
        }
        if (node.isNumber()) {
            String symbolic = symbolicExact(node.asText());
            if (symbolic != null) {
                return NODES.textNode(symbolic);
            }
            return node.isIntegralNumber() ? NODES.numberNode(node.bigIntegerValue()) : com.fasterxml.jackson.databind.node.DecimalNode.valueOf(node.decimalValue());
        }
        if (node.isTextual()) {
            return NODES.textNode(substitute(node.asText()));
        }
        return node.deepCopy();
    }

    private boolean isIgnored(String path) {
        return matchesAny(ignored, path);
    }

    private static boolean matchesAny(List<PathPattern> patterns, String path) {
        for (PathPattern p : patterns) {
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
