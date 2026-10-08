package com.bank.parity.target;

import com.bank.parity.auth.KeycloakTokenProvider;
import com.bank.parity.auth.TokenProvider;
import com.bank.parity.scenario.Templates;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Plays operations over HTTP using a route table, base URLs per service and a token provider. */
public final class HttpTarget implements Target {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String name;
    private final RouteTable routes;
    private final Map<String, String> baseUrls;
    private final TokenProvider tokens;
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

        String path = Templates.renderText(route.path(), vars);
        JsonNode payload = route.transformRequest(body, vars);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(stripSlash(base) + path))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json");
        route.headers().forEach((k, v) -> request.header(k, Templates.renderText(v, vars)));
        try {
            tokens.tokenFor(actor, vars, route.service()).ifPresent(t -> request.header("Authorization", "Bearer " + t));
        } catch (KeycloakTokenProvider.UnsupportedActorException e) {
            return Exchange.notRunnable(e.getMessage());
        }
        if (payload != null) {
            request.header("Content-Type", "application/json")
                    .method(route.method(), HttpRequest.BodyPublishers.ofString(payload.toString()));
        } else {
            request.method(route.method(), HttpRequest.BodyPublishers.noBody());
        }

        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return Exchange.of(response.statusCode(), route.transformResponse(parse(response.body())));
        } catch (IOException e) {
            return Exchange.transportError(e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Exchange.transportError("interrupted");
        }
    }

    private static JsonNode parse(String raw) {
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
