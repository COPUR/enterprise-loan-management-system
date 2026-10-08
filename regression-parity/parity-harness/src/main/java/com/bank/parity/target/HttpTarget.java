package com.bank.parity.target;

import com.bank.parity.auth.AccessToken;
import com.bank.parity.auth.DpopKeys;
import com.bank.parity.auth.DpopProof;
import com.bank.parity.auth.KeycloakTokenProvider;
import com.bank.parity.auth.TokenProvider;
import com.bank.parity.scenario.Templates;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import com.nimbusds.jose.jwk.ECKey;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;

/** Plays operations over HTTP using a route table, base URLs per service and a token provider. */
public final class HttpTarget implements Target {

    // decimals as BigDecimal: money keeps its exact value and scale (ADR-029 section 2.3)
    private static final ObjectMapper MAPPER = com.fasterxml.jackson.databind.json.JsonMapper.builder()
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(com.fasterxml.jackson.databind.cfg.JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .build();

    private final String name;
    private final RouteTable routes;
    private final Map<String, String> baseUrls;
    private final TokenProvider tokens;
    private final ECKey ephemeralKey = DpopKeys.ephemeral();
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    public HttpTarget(String name, RouteTable routes, Map<String, String> baseUrls, TokenProvider tokens) {
        this.name = name;
        this.routes = routes;
        this.baseUrls = Map.copyOf(baseUrls);
        this.tokens = tokens;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Exchange execute(String operation, String actor, Map<String, String> pathParams, JsonNode body,
                            Map<String, JsonNode> variables) {
        return execute(operation, actor, pathParams, body, variables, RequestExtras.NONE);
    }

    @Override
    public Exchange execute(String operation, String actor, Map<String, String> pathParams, JsonNode body,
                            Map<String, JsonNode> variables, RequestExtras extras) {
        Optional<Route> found = routes.route(operation);
        if (found.isEmpty()) {
            return Exchange.notRunnable("no route for " + operation + " on " + name);
        }
        Route route = found.get();
        String base = baseUrls.get(route.service());
        if (base == null || base.isBlank()) {
            return Exchange.notRunnable("no base URL for " + route.service() + " on " + name);
        }

        Map<String, JsonNode> vars = new HashMap<>(variables);
        pathParams.forEach((k, v) -> vars.put(k, JsonNodeFactory.instance.textNode(Templates.renderText(v, variables))));

        String url = stripSlash(base) + Templates.renderText(route.path(), vars);
        String query = query(extras.query(), vars);
        JsonNode payload = route.transformRequest(body, vars);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(query.isEmpty() ? url : url + "?" + query))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json");
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        route.headers().forEach((k, v) -> headers.put(k, Templates.renderText(v, vars)));
        extras.headers().forEach((k, v) -> {
            headers.remove(k);
            headers.put(k, Templates.renderText(v, vars));
        });
        // set when this target signed the request's DPoP proof, so a nonce challenge can be answered
        ECKey proofKey = null;
        String proofToken = null;
        if (!headers.containsKey("Authorization")) {
            try {
                Optional<AccessToken> token = tokens.accessTokenFor(actor, vars, route.service());
                if (token.isPresent()) {
                    proofKey = authorize(headers, route, url, token.get(), extras.headers().keySet());
                    proofToken = token.get().value();
                }
            } catch (KeycloakTokenProvider.UnsupportedActorException e) {
                return Exchange.notRunnable(e.getMessage());
            } catch (RuntimeException e) {
                // token endpoint refused or unreachable: an environment error, never a crash of the run
                return Exchange.transportError("no token for actor " + actor + ": " + e.getMessage());
            }
        }
        if (payload != null) {
            request.header("Content-Type", "application/json")
                    .method(route.method(), HttpRequest.BodyPublishers.ofString(payload.toString()));
        } else {
            request.method(route.method(), HttpRequest.BodyPublishers.noBody());
        }

        try {
            HttpResponse<String> response = client.send(withHeaders(request.copy(), headers).build(),
                    HttpResponse.BodyHandlers.ofString());
            Optional<String> nonce = response.headers().firstValue("DPoP-Nonce");
            if (proofKey != null && response.statusCode() == 401 && nonce.isPresent()
                    && response.headers().allValues("WWW-Authenticate").stream().anyMatch(v -> v.contains("use_dpop_nonce"))) {
                // RFC 9449 section 9: the resource server wants its nonce in the proof; answer once
                headers.put("DPoP", DpopProof.create(proofKey, route.method(), url, proofToken, nonce.get()));
                response = client.send(withHeaders(request.copy(), headers).build(), HttpResponse.BodyHandlers.ofString());
            }
            return Exchange.of(response.statusCode(), route.transformResponse(parse(response.body())),
                    response.headers().map());
        } catch (IOException e) {
            return Exchange.transportError(e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Exchange.transportError("interrupted");
        }
    }

    /**
     * Bearer, or DPoP with a proof signed by the token's bound key (or a throwaway key for unbound tokens).
     * Returns the key when this target signed the proof (not when the step supplies its own {@code DPoP}).
     */
    private ECKey authorize(Map<String, String> headers, Route route, String url, AccessToken token,
                            Set<String> stepHeaders) {
        if (!route.dpop()) {
            headers.put("Authorization", "Bearer " + token.value());
            return null;
        }
        ECKey key = token.bound() ? token.dpopKey() : ephemeralKey;
        headers.put("Authorization", "DPoP " + token.value());
        if (stepHeaders.stream().anyMatch("DPoP"::equalsIgnoreCase)) {
            return null;
        }
        headers.put("DPoP", DpopProof.create(key, route.method(), url, token.value()));
        return key;
    }

    private static HttpRequest.Builder withHeaders(HttpRequest.Builder request, Map<String, String> headers) {
        headers.forEach((k, v) -> {
            // an empty step header means: send this request without it (missing-header scenarios)
            if (!v.isEmpty()) {
                request.header(k, v);
            }
        });
        return request;
    }

    private static String query(Map<String, String> params, Map<String, JsonNode> vars) {
        StringJoiner out = new StringJoiner("&");
        params.forEach((k, v) -> out.add(URLEncoder.encode(k, StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(Templates.renderText(v, vars), StandardCharsets.UTF_8)));
        return out.toString();
    }

    static JsonNode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(raw);
        } catch (IOException e) {
            return JsonNodeFactory.instance.textNode(raw);
        }
    }

    private static String stripSlash(String base) {
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
