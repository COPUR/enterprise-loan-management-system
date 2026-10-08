package com.bank.parity.openfinance;

import com.bank.parity.auth.Actor;
import com.bank.parity.auth.ActorRegistry;
import com.bank.parity.auth.LocalJwtIssuer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One local issuer (the harness's LocalJwtIssuer) plus one open finance oracle on a random port, with its own
 * in-memory state. Actors are the catalog's plus open finance callers shaped like the mapping files ask:
 * {@code azp} = the TPP id the monolith request names in {@code x-fapi-financial-id}, {@code customer_id} = the
 * consent's customer (PSU-001 for the AIS/metadata seeds, CORP-001 for the treasury seeds).
 */
final class OpenFinanceOracleFixture implements AutoCloseable {

    static final Path CATALOG = Path.of("../catalog");
    static final ObjectMapper MAPPER = new ObjectMapper();

    /** PSU-001 through TPP-001: the owner of the seeded AIS and metadata consents. */
    static final String TPP_PSU = "of_tpp_psu";
    /** CORP-001 through TPP-001: the owner of the seeded treasury consents. */
    static final String TPP_CORPORATE = "of_tpp_corporate";
    /** TPP-001 acting for itself (client credentials): payee checks, consent creation. */
    static final String TPP_CLIENT = "of_tpp_client";
    static final String ANONYMOUS = "anonymous";

    final LocalJwtIssuer issuer;
    final ConfigurableApplicationContext oracle;
    final String baseUrl;
    private final HttpClient http = HttpClient.newHttpClient();

    OpenFinanceOracleFixture() {
        Map<String, Actor> actors = new HashMap<>(ActorRegistry.load(CATALOG.resolve("actors.yaml")).all());
        actors.put(TPP_PSU, new Actor(TPP_PSU, List.of("customer"), "PSU-001", null, "TPP-001", false));
        actors.put(TPP_CORPORATE, new Actor(TPP_CORPORATE, List.of("customer"), "CORP-001", null, "TPP-001", false));
        actors.put(TPP_CLIENT, new Actor(TPP_CLIENT, List.of("tpp"), "service-account-tpp-001", null, "TPP-001", false));
        issuer = LocalJwtIssuer.start(new ActorRegistry(actors));
        oracle = new SpringApplicationBuilder(OpenFinanceOracleApplication.class)
                .run("--server.port=0",
                        "--oracle.oidc.issuer-uri=" + issuer.issuerUri(),
                        "--oracle.oidc.jwk-set-uri=" + issuer.jwksUri(),
                        "--spring.main.banner-mode=off");
        int port = ((WebServerApplicationContext) oracle).getWebServer().getPort();
        baseUrl = "http://127.0.0.1:" + port;
    }

    String token(String actor) {
        return issuer.tokenFor(actor, Map.of(), "svc-of-oracle").orElseThrow();
    }

    /** Headers every FAPI call carries: a fresh interaction id, the TPP header and a DPoP proof placeholder. */
    static Map<String, String> fapiHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-FAPI-Interaction-ID", "ix-" + UUID.randomUUID());
        headers.put("x-fapi-financial-id", "TPP-001");
        headers.put("DPoP", "proof-not-verified-by-the-monolith");
        return headers;
    }

    HttpResponse<String> call(String method, String path, Map<String, String> headers, String body) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + path));
        headers.forEach(b::header);
        if (body != null) {
            b.header("Content-Type", "application/json");
        }
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        try {
            return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** A FAPI call as {@code actor}, with the Authorization scheme the caller picks (Bearer or DPoP). */
    HttpResponse<String> fapi(String method, String path, String actor, String scheme, Map<String, String> extra,
                              String body) {
        Map<String, String> headers = fapiHeaders();
        headers.putAll(extra);
        if (!ANONYMOUS.equals(actor)) {
            headers.put("Authorization", scheme + " " + token(actor));
        }
        return call(method, path, headers, body);
    }

    static JsonNode json(HttpResponse<String> response) {
        try {
            return MAPPER.readTree(response.body());
        } catch (IOException e) {
            throw new IllegalStateException("not JSON: " + response.body(), e);
        }
    }

    @Override
    public void close() {
        oracle.close();
        issuer.close();
    }
}
