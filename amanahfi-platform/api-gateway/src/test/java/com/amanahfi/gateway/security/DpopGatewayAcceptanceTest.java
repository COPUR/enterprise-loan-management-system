package com.amanahfi.gateway.security;

import com.amanahfi.gateway.ApiGatewayApplication;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = {ApiGatewayApplication.class, DpopGatewayAcceptanceTest.TestSecurityBeans.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles("test")
class DpopGatewayAcceptanceTest {

    private static HttpServer downstreamServer;
    private static int downstreamPort;
    private static final AtomicReference<String> lastSeenDownstreamJkt = new AtomicReference<>();

    private static ECKey clientKeyA;
    private static ECKey clientKeyB;
    private static RSAKey authServerKey;

    @LocalServerPort
    private int gatewayPort;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeAll
    static void startDownstreamAndInitKeys() throws Exception {
        clientKeyA = new ECKeyGenerator(Curve.P_256).keyID("client-a").generate();
        clientKeyB = new ECKeyGenerator(Curve.P_256).keyID("client-b").generate();
        authServerKey = new RSAKeyGenerator(2048).keyID("auth-1").generate();

        downstreamServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        downstreamServer.createContext("/api/v1/", exchange -> {
            lastSeenDownstreamJkt.set(exchange.getRequestHeaders().getFirst("X-DPoP-JKT"));
            byte[] body = "{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        downstreamServer.start();
        downstreamPort = downstreamServer.getAddress().getPort();
    }

    @AfterAll
    static void stopDownstream() {
        if (downstreamServer != null) {
            downstreamServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        String downstreamBase = "http://127.0.0.1:" + downstreamPort;
        registry.add("gateway.routes.onboarding-uri", () -> downstreamBase);
        registry.add("gateway.routes.accounts-uri", () -> downstreamBase);
        registry.add("gateway.routes.payments-uri", () -> downstreamBase);
        registry.add("gateway.routes.murabaha-uri", () -> downstreamBase);
        registry.add("gateway.routes.compliance-uri", () -> downstreamBase);
        registry.add("gateway.routes.oauth-uri", () -> downstreamBase);
        registry.add("gateway.routes.admin-uri", () -> downstreamBase);
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> "https://issuer.example.test/oauth2");
        registry.add("spring.cloud.compatibility-verifier.enabled", () -> "false");
    }

    @TestConfiguration
    static class TestSecurityBeans {
        @Bean
        @Primary
        ReactiveJwtDecoder testJwtDecoder() throws Exception {
            return NimbusReactiveJwtDecoder.withPublicKey(authServerKey.toRSAPublicKey()).build();
        }
    }

    @Test
    void scenarioValidEs256DpopWithDpopAuthSchemePropagatesVerifiedThumbprint() throws Exception {
        lastSeenDownstreamJkt.set(null);
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String targetUri = "http://localhost:" + gatewayPort + "/api/v1/payments/123";
        String proof = signDpopProof(clientKeyA, "GET", targetUri, accessToken);

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/api/v1/payments/123")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", proof)
                .header("X-DPoP-JKT", "forged-client-jkt")
                .exchange()
                .expectStatus().isOk();

        assertThat(lastSeenDownstreamJkt.get()).isEqualTo(jkt);
    }

    @Test
    void scenarioForgedDpopSignatureIsRejectedWith401AndDpopChallenge() throws Exception {
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String targetUri = "http://localhost:" + gatewayPort + "/api/v1/payments/123";
        String proof = signDpopProof(clientKeyA, "GET", targetUri, accessToken);
        String[] parts = proof.split("\\.");
        String tampered = parts[0] + "." + parts[1] + ".tampered_signature";

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/api/v1/payments/123")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", tampered)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE, value -> assertThat(value).startsWith("DPoP"))
                .expectHeader().exists("DPoP-Nonce");
    }

    @Test
    void scenarioProtectedAccountsRouteRequiresDpopProof() throws Exception {
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/api/v1/accounts/ACC-001")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE, value -> assertThat(value).startsWith("DPoP"));
    }

    @Test
    void scenarioCnfJktMismatchIsRejected() throws Exception {
        String boundToA = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(boundToA);
        String targetUri = "http://localhost:" + gatewayPort + "/api/v1/murabaha/contracts";
        String proofFromB = signDpopProof(clientKeyB, "GET", targetUri, accessToken);

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/api/v1/murabaha/contracts")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", proofFromB)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE, value -> assertThat(value).startsWith("DPoP"));
    }

    @Test
    void scenarioPublicHealthEndpointDoesNotRequireDpop() {
        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/actuator/health")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void scenarioReplayedDpopProofIsRejectedWith401InvalidDpopProof() throws Exception {
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String targetUri = "http://localhost:" + gatewayPort + "/api/v1/payments/replay-1";
        String proof = signDpopProof(clientKeyA, "GET", targetUri, accessToken);

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/api/v1/payments/replay-1")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", proof)
                .exchange()
                .expectStatus().isOk();

        client.get()
                .uri("/api/v1/payments/replay-1")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", proof)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE,
                        value -> assertThat(value).contains("error=\"invalid_dpop_proof\""));
    }

    @Test
    void scenarioRejectionPublishesAuditApplicationEventAndIncrementsMicrometerCounter() throws Exception {
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/api/v1/payments/audit-check")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .exchange()
                .expectStatus().isUnauthorized();

        List<AuditEvent> failedEvents = auditEventRepository.find(null, null, "DPOP_VALIDATION_FAILED");
        assertThat(failedEvents).isNotEmpty();

        Counter failureCounter = meterRegistry.find("gateway.dpop.validation.failures").counter();
        assertThat(failureCounter).isNotNull();
        assertThat(failureCounter.count()).isGreaterThanOrEqualTo(1.0);
    }

    @Test
    void scenarioHighValuePaymentsEnforceHighValueScopeBeforeGeneralPaymentsRule() throws Exception {
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String standardToken = mintAccessToken(jkt, List.of("payments", "accounts"));
        String highValueToken = mintAccessToken(jkt, List.of("payments", "high-value"));
        String targetUri = "http://localhost:" + gatewayPort + "/api/v1/payments/high-value/9001";

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri("/api/v1/payments/high-value/9001")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + standardToken)
                .header("DPoP", signDpopProof(clientKeyA, "GET", targetUri, standardToken))
                .exchange()
                .expectStatus().isForbidden();

        client.get()
                .uri("/api/v1/payments/high-value/9001")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + highValueToken)
                .header("DPoP", signDpopProof(clientKeyA, "GET", targetUri, highValueToken))
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void scenarioCsrfProtectionRejectsStateChangingRequestWithoutTokenAuthWhileAllowingStatelessDpopPost() throws Exception {
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String targetUri = "http://localhost:" + gatewayPort + "/api/v1/payments/csrf-check";
        String proof = signDpopProof(clientKeyA, "POST", targetUri, accessToken);

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.post()
                .uri("/api/v1/payments/csrf-check")
                .header(HttpHeaders.ORIGIN, "https://attacker.example.test")
                .exchange()
                .expectStatus().isForbidden();

        client.post()
                .uri("/api/v1/payments/csrf-check")
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", proof)
                .exchange()
                .expectStatus().isOk();
    }

    private static String mintAccessToken(String jkt) throws Exception {
        return mintAccessToken(jkt, List.of("payments", "accounts"));
    }

    private static String mintAccessToken(String jkt, List<String> scopes) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("cust-acceptance-1")
                .issuer("https://issuer.example.test/oauth2")
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("scope", scopes)
                .claim("cnf", Map.of("jkt", jkt))
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(authServerKey.getKeyID()).build(),
                claims
        );
        jwt.sign(new RSASSASigner(authServerKey));
        return jwt.serialize();
    }

    private static String signDpopProof(ECKey key, String htm, String htu, String accessToken) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(accessToken.getBytes(StandardCharsets.US_ASCII));
        String ath = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256)
                        .type(new JOSEObjectType("dpop+jwt"))
                        .jwk(key.toPublicJWK())
                        .build(),
                new JWTClaimsSet.Builder()
                        .jwtID(UUID.randomUUID().toString())
                        .claim("htm", htm)
                        .claim("htu", htu)
                        .issueTime(Date.from(Instant.now()))
                        .claim("ath", ath)
                        .build()
        );
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }
}
