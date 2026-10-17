package com.bank.parity.events;

import com.bank.parity.json.ExactJson;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The monolith oracle's event recorder over HTTP (design section 2.1): {@code GET /__oracle/events/watermark}
 * answers {@code {"recorder":"on","watermark":17}}, {@code GET /__oracle/events?since=17} the events recorded
 * after it, each {@code {seq, basis, type, aggregateType, aggregateId, payload}} with {@code basis}
 * {@code registered} (loan and payment events the monolith never publishes) or {@code published} (customer
 * events). While the recorder is on ({@code ORACLE_PARITY_ENDPOINTS=true}) the oracle serves {@code /__oracle/**}
 * {@code permitAll} (OracleSecurityConfiguration); the source still sends the run's monolith token ({@code bearer})
 * when it has one, which the oracle ignores there. With the recorder off the path is unmapped: 404 (with a token;
 * 401 without one), and the source is {@link #unavailable()} with that reason, so the facet is reported
 * NOT_COMPARED, never silently matched.
 */
public final class OracleEventSource implements EventSource {

    /** The one store this source reads; its position is the recorder's watermark. */
    public static final String STORE = "oracle";
    private static final String WATERMARK_PATH = "/__oracle/events/watermark";
    private static final String EVENTS_PATH = "/__oracle/events?since=";

    private final String baseUrl;
    private final Supplier<Optional<String>> bearer;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    private Optional<String> probed;

    /** Without a token: only for an oracle whose security is off (tests). */
    public OracleEventSource(String baseUrl) {
        this(baseUrl, Optional::empty);
    }

    /** @param bearer the run's monolith access token (a banker of the catalog's actors), asked per request */
    public OracleEventSource(String baseUrl, Supplier<Optional<String>> bearer) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.bearer = bearer;
    }

    @Override
    public synchronized Optional<String> unavailable() {
        if (probed == null) {
            probed = probe();
        }
        return probed;
    }

    private Optional<String> probe() {
        try {
            HttpResponse<String> response = get(WATERMARK_PATH);
            if (response.statusCode() == 404) {
                return Optional.of("oracle recorder off (" + baseUrl + WATERMARK_PATH + " answered 404)");
            }
            if (response.statusCode() == 401) {
                return Optional.of(bearer.get().isPresent()
                        ? "oracle recorder refused the run's monolith token (401 at " + baseUrl + WATERMARK_PATH + ")"
                        : "oracle recorder answered 401 without a monolith token (use --local-issuer or --token-endpoint)");
            }
            if (response.statusCode() != 200) {
                return Optional.of("oracle recorder answered " + response.statusCode() + " at " + baseUrl + WATERMARK_PATH);
            }
            return Optional.empty();
        } catch (IllegalStateException e) {
            return Optional.of("oracle recorder unreachable: " + e.getMessage());
        }
    }

    @Override
    public Watermark watermark() {
        JsonNode body = json(get(WATERMARK_PATH), WATERMARK_PATH);
        return new Watermark(Map.of(STORE, body.path("watermark").asLong()));
    }

    @Override
    public List<RecordedEvent> since(Watermark mark) {
        String path = EVENTS_PATH + mark.position(STORE);
        JsonNode body = json(get(path), path);
        List<RecordedEvent> out = new ArrayList<>();
        for (JsonNode e : body.path("events")) {
            out.add(new RecordedEvent(e.path("seq").asLong(), e.path("basis").asText(), e.path("type").asText(),
                    e.path("aggregateType").asText(null), e.path("aggregateId").asText(null), e.path("payload")));
        }
        return out;
    }

    @Override
    public String describe() {
        return "oracle recorder at " + baseUrl;
    }

    private HttpResponse<String> get(String path) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .GET();
        try {
            bearer.get().ifPresent(token -> request.header("Authorization", "Bearer " + token));
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("oracle recorder " + baseUrl + path + ": " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage()), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted reading " + baseUrl + path, e);
        }
    }

    private static JsonNode json(HttpResponse<String> response, String path) {
        if (response.statusCode() != 200) {
            throw new IllegalStateException("oracle recorder " + path + " answered " + response.statusCode());
        }
        JsonNode body = ExactJson.parse(response.body());
        if (body == null || !body.isObject()) {
            throw new IllegalStateException("oracle recorder " + path + " answered no JSON object");
        }
        return body;
    }
}
