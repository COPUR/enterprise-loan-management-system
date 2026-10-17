package com.bank.parity.migrated;

import com.bank.parity.target.Exchange;
import com.bank.parity.target.Target;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The monolith side of a migrated read (section 1.5): answers 200 with the projected body of the key the step
 * names, 404 for a key the projection does not hold. Labelled {@code legacy-rows}: it is the rows through the
 * reviewed projection, never the monolith's behaviour.
 */
public final class ProjectionTarget implements Target {

    public static final String NAME = "legacy-rows";

    private final String keyParam;
    private final Map<String, Map<String, JsonNode>> projections;

    /** @param projections operation to (key to body) */
    public ProjectionTarget(String keyParam, Map<String, Map<String, JsonNode>> projections) {
        this.keyParam = keyParam;
        Map<String, Map<String, JsonNode>> copy = new LinkedHashMap<>();
        projections.forEach((op, rows) -> copy.put(op, Collections.unmodifiableMap(new LinkedHashMap<>(rows))));
        this.projections = Collections.unmodifiableMap(copy);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Exchange execute(String operation, String actor, Map<String, String> pathParams, JsonNode body,
                            Map<String, JsonNode> variables) {
        Map<String, JsonNode> rows = projections.get(operation);
        if (rows == null) {
            return Exchange.notRunnable("no projection for " + operation + " on " + NAME);
        }
        String key = pathParams.get(keyParam);
        JsonNode row = key == null ? null : rows.get(key);
        if (row == null) {
            ObjectNode missing = JsonNodeFactory.instance.objectNode();
            missing.put("error", "not found");
            missing.put("key", key);
            return Exchange.of(404, missing);
        }
        return Exchange.of(200, row.deepCopy());
    }
}
