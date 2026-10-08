package com.bank.parity.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code ${name}} substitution. A string that is exactly one placeholder takes the variable's JSON type. */
public final class Templates {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z0-9_.-]+)}");
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private Templates() {
    }

    public static JsonNode render(JsonNode template, Map<String, JsonNode> vars) {
        if (template == null) {
            return null;
        }
        if (template.isObject()) {
            ObjectNode out = NODES.objectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = template.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> f = fields.next();
                out.set(f.getKey(), render(f.getValue(), vars));
            }
            return out;
        }
        if (template.isArray()) {
            ArrayNode out = NODES.arrayNode();
            template.forEach(item -> out.add(render(item, vars)));
            return out;
        }
        if (template.isTextual()) {
            String text = template.asText();
            Matcher whole = PLACEHOLDER.matcher(text);
            if (whole.matches()) {
                return lookup(whole.group(1), vars).deepCopy();
            }
            return NODES.textNode(renderText(text, vars));
        }
        return template.deepCopy();
    }

    public static String renderText(String text, Map<String, JsonNode> vars) {
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            JsonNode value = lookup(m.group(1), vars);
            m.appendReplacement(out, Matcher.quoteReplacement(value.isValueNode() ? value.asText() : value.toString()));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static JsonNode lookup(String name, Map<String, JsonNode> vars) {
        JsonNode value = vars.get(name);
        if (value == null) {
            throw new IllegalArgumentException("unknown variable ${" + name + "}");
        }
        return value;
    }
}
