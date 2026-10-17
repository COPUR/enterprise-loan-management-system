package com.bank.parity.target;

import com.bank.parity.scenario.Templates;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How one neutral operation is called on one target.
 *
 * @param service  base-URL key ({@code monolith} or a service id such as {@code svc-ln-loan-lifecycle});
 *                 also the token audience
 * @param headers    extra request headers, templated (e.g. {@code x-idempotency-key: ${runId}-reserve})
 * @param authScheme scheme this side expects: {@code bearer} (default) or {@code dpop} ({@code Authorization:
 *                   DPoP <token>} plus a fresh RFC 9449 proof per request)
 * @param effect     whether the operation moves state: {@code write} or {@code read}; null decides by the method
 *                   (GET, HEAD and OPTIONS read, anything else writes). A POST lookup says {@code read}, a GET that
 *                   moves state says {@code write}. The stored-state facet rests on it (design section 4).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Route(String service, String method, String path, Map<String, String> headers,
                    RequestTransform request, ResponseTransform response, String authScheme, String effect) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    /**
     * @param replace dotted field path (e.g. {@code Data.ConsentId}) to a templated value that replaces the field's
     *                value when the step sends that field; never adds a field. For a side whose own fixtures differ,
     *                such as the monolith's seeded bulk consent.
     */
    public record RequestTransform(Map<String, JsonNode> set, Map<String, String> rename, List<String> remove,
                                   Map<String, JsonNode> replace) {

        public RequestTransform(Map<String, JsonNode> set, Map<String, String> rename, List<String> remove) {
            this(set, rename, remove, null);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ResponseTransform(Map<String, String> rename) {
    }

    @JsonCreator
    public Route {
        headers = headers == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        authScheme = authScheme == null || authScheme.isBlank() ? "bearer" : authScheme.toLowerCase(Locale.ROOT);
        if (!authScheme.equals("bearer") && !authScheme.equals("dpop")) {
            throw new IllegalArgumentException("authScheme must be bearer or dpop, not " + authScheme);
        }
        effect = effect == null || effect.isBlank() ? null : effect.toLowerCase(Locale.ROOT);
        if (effect != null && !effect.equals(EFFECT_READ) && !effect.equals(EFFECT_WRITE)) {
            throw new IllegalArgumentException("effect must be read or write, not " + effect);
        }
    }

    public Route(String service, String method, String path, Map<String, String> headers,
                 RequestTransform request, ResponseTransform response, String authScheme) {
        this(service, method, path, headers, request, response, authScheme, null);
    }

    public Route(String service, String method, String path, Map<String, String> headers,
                 RequestTransform request, ResponseTransform response) {
        this(service, method, path, headers, request, response, null, null);
    }

    private static final String EFFECT_READ = "read";
    private static final String EFFECT_WRITE = "write";
    private static final java.util.Set<String> READ_METHODS = java.util.Set.of("GET", "HEAD", "OPTIONS");

    /** Whether a call of this route may move stored state: the declared effect, else by the HTTP method. */
    public boolean writes() {
        if (effect != null) {
            return effect.equals(EFFECT_WRITE);
        }
        return method == null || !READ_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    public static Route simple(String service, String method, String path) {
        return new Route(service, method, path, Map.of(), null, null);
    }

    public boolean dpop() {
        return authScheme.equals("dpop");
    }

    /** Neutral body to this target's body. Top-level fields, except {@code replace}, which takes a dotted path. */
    public JsonNode transformRequest(JsonNode body, Map<String, JsonNode> vars) {
        if (request == null || body == null || !body.isObject()) {
            return body;
        }
        ObjectNode out = body.deepCopy();
        if (request.remove() != null) {
            request.remove().forEach(out::remove);
        }
        if (request.rename() != null) {
            request.rename().forEach((from, to) -> {
                JsonNode value = out.remove(from);
                if (value != null) {
                    out.set(to, value);
                }
            });
        }
        if (request.replace() != null) {
            request.replace().forEach((path, value) -> replace(out, path, Templates.render(value, vars)));
        }
        if (request.set() != null) {
            request.set().forEach((field, value) -> {
                if (!out.has(field)) {
                    out.set(field, Templates.render(value, vars));
                }
            });
        }
        return out;
    }

    private static void replace(ObjectNode root, String path, JsonNode value) {
        String[] fields = path.split("\\.");
        JsonNode parent = root;
        for (int i = 0; i < fields.length - 1; i++) {
            parent = parent.get(fields[i]);
            if (parent == null || !parent.isObject()) {
                return;
            }
        }
        String last = fields[fields.length - 1];
        if (parent.has(last)) {
            ((ObjectNode) parent).set(last, value);
        }
    }

    /** This target's response body back to neutral field names. */
    public JsonNode transformResponse(JsonNode body) {
        if (response == null || response.rename() == null || body == null || !body.isObject()) {
            return body;
        }
        ObjectNode out = body.deepCopy();
        response.rename().forEach((from, to) -> {
            JsonNode value = out.remove(from);
            if (value != null) {
                out.set(to, value);
            }
        });
        return out;
    }
}
