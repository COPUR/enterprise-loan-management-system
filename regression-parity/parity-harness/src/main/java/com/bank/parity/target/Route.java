package com.bank.parity.target;

import com.bank.parity.scenario.Templates;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;

/**
 * How one neutral operation is called on one target.
 *
 * @param service  base-URL key ({@code monolith} or a service id such as {@code svc-ln-loan-lifecycle});
 *                 also the token audience
 * @param headers  extra request headers, templated (e.g. {@code x-idempotency-key: ${runId}-reserve})
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Route(String service, String method, String path, Map<String, String> headers,
                    RequestTransform request, ResponseTransform response) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RequestTransform(Map<String, JsonNode> set, Map<String, String> rename, List<String> remove) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ResponseTransform(Map<String, String> rename) {
    }

    public Route {
        headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    public static Route simple(String service, String method, String path) {
        return new Route(service, method, path, Map.of(), null, null);
    }

    /** Neutral body to this target's body. Top-level fields only, which covers every mapping so far. */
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
        if (request.set() != null) {
            request.set().forEach((field, value) -> {
                if (!out.has(field)) {
                    out.set(field, Templates.render(value, vars));
                }
            });
        }
        return out;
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
