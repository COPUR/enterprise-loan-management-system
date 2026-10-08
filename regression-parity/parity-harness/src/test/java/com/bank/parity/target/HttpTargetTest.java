package com.bank.parity.target;

import com.bank.parity.auth.TokenProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class HttpTargetTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private final AtomicReference<String> lastAudience = new AtomicReference<>();
    private final java.util.List<String> proofs = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final AtomicReference<String> lastQuery = new AtomicReference<>();
    private final AtomicReference<com.sun.net.httpserver.Headers> lastHeaders = new AtomicReference<>();

    private volatile String rsNonce;
    private volatile boolean rotateRsNonce;

    private static String nonceOf(String proof) {
        try {
            return proof == null ? null : (String) com.nimbusds.jwt.SignedJWT.parse(proof).getJWTClaimsSet().getClaim("nonce");
        } catch (java.text.ParseException e) {
            return null;
        }
    }

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastHeaders.set(exchange.getRequestHeaders());
            lastQuery.set(exchange.getRequestURI().getRawQuery());
            String proof = exchange.getRequestHeaders().getFirst("DPoP");
            if (proof != null) {
                proofs.add(proof);
            }
            String nonce = rsNonce;
            if (nonce != null && !nonce.equals(nonceOf(proof))) {
                exchange.getResponseHeaders().add("WWW-Authenticate",
                        "DPoP error=\"use_dpop_nonce\", error_description=\"Resource server requires nonce in DPoP proof\"");
                exchange.getResponseHeaders().add("DPoP-Nonce", nonce);
                if (rotateRsNonce) {
                    rsNonce = nonce + "x";
                }
                exchange.sendResponseHeaders(401, -1);
                exchange.close();
                return;
            }
            exchange.getResponseHeaders().add("ETag", "\"e-1\"");
            lastPath.set(exchange.getRequestURI().getPath());
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = exchange.getRequestURI().getPath().equals("/plain")
                    ? "boom".getBytes(StandardCharsets.UTF_8)
                    : "{\"id\":\"T-1\",\"displayName\":\"widget\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type",
                    exchange.getRequestURI().getPath().equals("/plain") ? "text/plain" : "application/json");
            exchange.sendResponseHeaders(exchange.getRequestURI().getPath().equals("/plain") ? 500 : 201, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private TokenProvider tokens() {
        return (actor, vars, audience) -> {
            lastAudience.set(audience);
            return actor.equals("anonymous") ? Optional.empty() : Optional.of("tok-" + actor);
        };
    }

    private HttpTarget target(Map<String, String> baseUrls) {
        RouteTable routes = RouteTable.load(Path.of("src/test/resources/catalog-fixture/routes/services.yaml"));
        return new HttpTarget("services", routes, baseUrls, tokens());
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void sendsTransformedRequestWithBearerTokenScopedToTheService() throws Exception {
        HttpTarget target = target(Map.of("svc-demo", base()));
        JsonNode body = mapper.readTree("{\"name\":\"widget\"}");

        Exchange ex = target.execute("demo.create", "banker", Map.of(), body,
                Map.of("currency", mapper.readTree("\"USD\"")));

        assertThat(ex.runnable()).isTrue();
        assertThat(ex.status()).isEqualTo(201);
        assertThat(ex.body()).isEqualTo(mapper.readTree("{\"id\":\"T-1\",\"name\":\"widget\"}"));
        assertThat(lastAuth.get()).isEqualTo("Bearer tok-banker");
        assertThat(lastAudience.get()).isEqualTo("svc-demo");
        assertThat(mapper.readTree(lastBody.get()))
                .isEqualTo(mapper.readTree("{\"displayName\":\"widget\",\"currency\":\"USD\"}"));
    }

    @Test
    void rendersPathParamsFromVariables() {
        HttpTarget target = target(Map.of("svc-demo", base()));

        target.execute("demo.get", "anonymous", Map.of("thingId", "${thingId}"), null,
                Map.of("thingId", mapper.getNodeFactory().textNode("T-9")));

        assertThat(lastPath.get()).isEqualTo("/things/T-9");
        assertThat(lastAuth.get()).isNull();
    }

    @Test
    void unknownOperationIsNotRunnable() {
        Exchange ex = target(Map.of("svc-demo", base())).execute("demo.delete", "banker", Map.of(), null, Map.of());

        assertThat(ex.runnable()).isFalse();
        assertThat(ex.notRunnableReason()).contains("no route");
    }

    @Test
    void serviceWithoutBaseUrlIsNotRunnable() {
        Exchange ex = target(Map.of()).execute("demo.get", "banker", Map.of("thingId", "x"), null, Map.of());

        assertThat(ex.runnable()).isFalse();
        assertThat(ex.notRunnableReason()).contains("svc-demo");
    }

    @Test
    void nonJsonBodiesAreKeptAsText() {
        RouteTable routes = RouteTable.of("services", Map.of("demo.plain", Route.simple("svc-demo", "GET", "/plain")));
        HttpTarget target = new HttpTarget("services", routes, Map.of("svc-demo", base()), tokens());

        Exchange ex = target.execute("demo.plain", "banker", Map.of(), null, Map.of());

        assertThat(ex.status()).isEqualTo(500);
        assertThat(ex.body().asText()).isEqualTo("boom");
    }

    @Test
    void connectionFailureIsReportedAsTransportError() {
        HttpTarget target = target(Map.of("svc-demo", "http://127.0.0.1:1"));

        Exchange ex = target.execute("demo.get", "banker", Map.of("thingId", "x"), null, Map.of());

        assertThat(ex.runnable()).isTrue();
        assertThat(ex.transportError()).isNotNull();
    }

    private final com.bank.parity.auth.DpopKeys keys = new com.bank.parity.auth.DpopKeys();

    private TokenProvider boundTokens() {
        return new TokenProvider() {
            @Override
            public Optional<String> tokenFor(String actor, Map<String, JsonNode> vars, String audience) {
                return accessTokenFor(actor, vars, audience).map(com.bank.parity.auth.AccessToken::value);
            }

            @Override
            public Optional<com.bank.parity.auth.AccessToken> accessTokenFor(String actor, Map<String, JsonNode> vars,
                                                                            String audience) {
                return Optional.of(actor.equals("tpp")
                        ? new com.bank.parity.auth.AccessToken("tok-tpp", keys.keyFor("tpp"))
                        : new com.bank.parity.auth.AccessToken("tok-" + actor, null));
            }
        };
    }

    private HttpTarget dpopTarget(String scheme) {
        Route route = new Route("svc-of", "GET", "/things/${thingId}", Map.of(), null, null, scheme);
        return new HttpTarget("services", RouteTable.of("services", Map.of("of.get", route)),
                Map.of("svc-of", base()), boundTokens());
    }

    @Test
    void dpopRoutesSendTheDpopSchemeAndAFreshProofForTheExactUrl() throws Exception {
        HttpTarget target = dpopTarget("dpop");
        RequestExtras extras = new RequestExtras(Map.of(), new java.util.LinkedHashMap<>(Map.of("page", "2")));

        target.execute("of.get", "tpp", Map.of("thingId", "T-1"), null, Map.of(), extras);
        target.execute("of.get", "tpp", Map.of("thingId", "T-1"), null, Map.of(), extras);

        assertThat(lastAuth.get()).isEqualTo("DPoP tok-tpp");
        assertThat(lastQuery.get()).isEqualTo("page=2");
        assertThat(proofs).hasSize(2);
        com.nimbusds.jwt.SignedJWT proof = com.nimbusds.jwt.SignedJWT.parse(proofs.getFirst());
        assertThat(proof.getJWTClaimsSet().getStringClaim("htu")).isEqualTo(base() + "/things/T-1");
        assertThat(proof.getJWTClaimsSet().getStringClaim("htm")).isEqualTo("GET");
        assertThat(proof.getHeader().getJWK().computeThumbprint()).isEqualTo(keys.keyFor("tpp").computeThumbprint());
        assertThat(proof.getJWTClaimsSet().getJWTID())
                .isNotEqualTo(com.nimbusds.jwt.SignedJWT.parse(proofs.get(1)).getJWTClaimsSet().getJWTID());
    }

    @Test
    void aResourceServerUseDpopNonceIsAnsweredOnceWithANewProof() throws Exception {
        rsNonce = "rs-1";

        Exchange ex = dpopTarget("dpop").execute("of.get", "tpp", Map.of("thingId", "T-1"), null, Map.of(), RequestExtras.NONE);

        assertThat(ex.status()).isEqualTo(201);
        assertThat(proofs).hasSize(2);
        com.nimbusds.jwt.SignedJWT retry = com.nimbusds.jwt.SignedJWT.parse(proofs.get(1));
        assertThat(retry.getJWTClaimsSet().getStringClaim("nonce")).isEqualTo("rs-1");
        assertThat(retry.getJWTClaimsSet().getStringClaim("ath")).isNotNull();
        assertThat(retry.getJWTClaimsSet().getJWTID())
                .isNotEqualTo(com.nimbusds.jwt.SignedJWT.parse(proofs.getFirst()).getJWTClaimsSet().getJWTID());
    }

    @Test
    void aSecondResourceServerNonceChallengeIsTheResponse() {
        rsNonce = "rs-1";
        rotateRsNonce = true;

        Exchange ex = dpopTarget("dpop").execute("of.get", "tpp", Map.of("thingId", "T-1"), null, Map.of(), RequestExtras.NONE);

        assertThat(ex.status()).isEqualTo(401);
        assertThat(proofs).hasSize(2);
    }

    @Test
    void aStepThatSuppliesItsOwnProofIsNotRetried() {
        rsNonce = "rs-1";

        Exchange ex = dpopTarget("dpop").execute("of.get", "tpp", Map.of("thingId", "T-1"), null, Map.of(),
                new RequestExtras(Map.of("DPoP", "unbound-proof"), Map.of()));

        assertThat(ex.status()).isEqualTo(401);
        assertThat(proofs).containsExactly("unbound-proof");
    }

    @Test
    void dpopRoutesStillSendAProofWhenTheTokenIsNotBound() {
        dpopTarget("dpop").execute("of.get", "banker", Map.of("thingId", "T-1"), null, Map.of(), RequestExtras.NONE);

        assertThat(lastAuth.get()).isEqualTo("DPoP tok-banker");
        assertThat(proofs).hasSize(1);
    }

    @Test
    void bearerRoutesSendBearerWithoutAProofEvenForBoundTokens() {
        dpopTarget(null).execute("of.get", "tpp", Map.of("thingId", "T-1"), null, Map.of(), RequestExtras.NONE);

        assertThat(lastAuth.get()).isEqualTo("Bearer tok-tpp");
        assertThat(proofs).isEmpty();
    }

    @Test
    void stepHeadersOverrideRouteHeadersAndResponseHeadersAreKept() {
        Route route = new Route("svc-of", "GET", "/things", Map.of("X-FAPI-Interaction-ID", "route-${stepId}",
                "X-Other", "o"), null, null, null);
        HttpTarget target = new HttpTarget("services", RouteTable.of("services", Map.of("of.list", route)),
                Map.of("svc-of", base()), boundTokens());
        java.util.Map<String, String> query = new java.util.LinkedHashMap<>();
        query.put("type", "a b");
        query.put("segment", "${segment}");

        Exchange ex = target.execute("of.list", "anonymous-ish", Map.of(), null,
                Map.of("segment", mapper.getNodeFactory().textNode("SME"), "stepId", mapper.getNodeFactory().textNode("s1")),
                new RequestExtras(Map.of("X-FAPI-Interaction-ID", "step-${segment}", "X-Consent-ID", "C-1"), query));

        assertThat(lastHeaders.get().getFirst("X-FAPI-Interaction-ID")).isEqualTo("step-SME");
        assertThat(lastHeaders.get().get("X-FAPI-Interaction-ID")).hasSize(1);
        assertThat(lastHeaders.get().getFirst("X-Consent-ID")).isEqualTo("C-1");
        assertThat(lastHeaders.get().getFirst("X-Other")).isEqualTo("o");
        assertThat(lastQuery.get()).isEqualTo("type=a+b&segment=SME");
        assertThat(ex.header("etag")).contains("\"e-1\"");
    }

    @Test
    void aTokenFailureIsATransportErrorWithTheReason() {
        TokenProvider failing = (actor, vars, audience) -> {
            throw new com.bank.parity.auth.TokenUnavailableException("token request for actor tpp failed: 401");
        };
        HttpTarget target = new HttpTarget("services", RouteTable.of("services",
                Map.of("of.get", Route.simple("svc-of", "GET", "/things"))), Map.of("svc-of", base()), failing);

        Exchange ex = target.execute("of.get", "tpp", Map.of(), null, Map.of());

        assertThat(ex.runnable()).isTrue();
        assertThat(ex.transportError()).contains("401");
    }

    @Test
    void anEmptyStepHeaderRemovesTheRouteHeaderOrTheProof() {
        Route route = new Route("svc-of", "GET", "/things", Map.of("X-FAPI-Interaction-ID", "ix-1",
                "x-fapi-financial-id", "TPP-001"), null, null, "dpop");
        HttpTarget target = new HttpTarget("services", RouteTable.of("services", Map.of("of.list", route)),
                Map.of("svc-of", base()), boundTokens());

        target.execute("of.list", "tpp", Map.of(), null, Map.of(),
                new RequestExtras(Map.of("x-fapi-financial-id", "", "DPoP", ""), Map.of()));

        assertThat(lastHeaders.get().containsKey("x-fapi-financial-id")).isFalse();
        assertThat(lastHeaders.get().getFirst("X-FAPI-Interaction-ID")).isEqualTo("ix-1");
        assertThat(lastAuth.get()).isEqualTo("DPoP tok-tpp");
        assertThat(proofs).isEmpty();
    }

    @Test
    void responsesKeepTheScaleAndPrecisionOfDecimals() {
        com.fasterxml.jackson.databind.JsonNode body = HttpTarget.parse("{\"a\":100.10,\"b\":12345678901234567.89}");

        assertThat(body.get("a").toString()).isEqualTo("100.10");
        assertThat(body.get("b").toString()).isEqualTo("12345678901234567.89");
    }
}
