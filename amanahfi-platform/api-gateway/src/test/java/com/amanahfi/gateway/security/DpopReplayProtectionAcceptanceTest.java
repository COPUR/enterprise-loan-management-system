package com.amanahfi.gateway.security;

import com.amanahfi.gateway.ApiGatewayApplication;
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
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Executable acceptance tests for {@code opf/09_dpop_replay_protection.feature}
 * (ELMS-7 / ST-005 / OF-03 / OF-FS-03 / OF-F03-02).
 */
@SpringBootTest(
        classes = {ApiGatewayApplication.class, DpopReplayProtectionAcceptanceTest.TestSecurityBeans.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles("test")
class DpopReplayProtectionAcceptanceTest {

    private static HttpServer downstreamServer;
    private static int downstreamPort;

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
        clientKeyA = new ECKeyGenerator(Curve.P_256).keyID("replay-client-a").generate();
        clientKeyB = new ECKeyGenerator(Curve.P_256).keyID("replay-client-b").generate();
        authServerKey = new RSAKeyGenerator(2048).keyID("replay-auth-1").generate();

        downstreamServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        downstreamServer.createContext("/api/v1/", exchange -> {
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
    void scenarioReplayedDpopProofIsRejectedWith401AndEmitsStructuredReplayAuditEvent() throws Exception {
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String targetPath = "/api/v1/payments/replay-audit-" + UUID.randomUUID();
        String targetUri = "http://localhost:" + gatewayPort + targetPath;
        String jti = "jti-replay-" + UUID.randomUUID();
        String proof = signDpopProof(clientKeyA, "GET", targetUri, accessToken, jti);

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        // First request with unique jti succeeds
        client.get()
                .uri(targetPath)
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", proof)
                .exchange()
                .expectStatus().isOk();

        // Replayed request with same jti is rejected with 401 + RFC 9449 challenge
        client.get()
                .uri(targetPath)
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                .header("DPoP", proof)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().exists("DPoP-Nonce")
                .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE, value -> assertThat(value).startsWith("DPoP"))
                .expectBody()
                .jsonPath("$.error").isEqualTo("invalid_dpop_proof");

        // Structured DPOP_REPLAY_DETECTED security audit event must be emitted with jti and jkt
        List<AuditEvent> replayEvents = auditEventRepository.find(null, null, "DPOP_REPLAY_DETECTED").stream()
                .filter(e -> jti.equals(e.getData().get("jti")))
                .toList();
        assertThat(replayEvents).hasSize(1);
        Map<String, Object> data = replayEvents.getFirst().getData();
        assertThat(data.get("jti")).isEqualTo(jti);
        assertThat(data.get("jkt")).isEqualTo(jkt);
        assertThat(data.get("method")).isEqualTo("GET");
        assertThat(data.get("path")).isEqualTo(targetPath);
        assertThat(data.get("error")).isEqualTo("invalid_dpop_proof");
        assertThat(String.valueOf(data.get("reason"))).containsIgnoringCase("replay");

        Counter replayCounter = meterRegistry.find("gateway.dpop.replay.detections").counter();
        assertThat(replayCounter).isNotNull();
        assertThat(replayCounter.count()).isGreaterThanOrEqualTo(1.0);
    }

    @Test
    void scenarioConcurrentReplayRaceAllowsExactlyOneRequestAndAuditsAllReplays() throws Exception {
        int concurrency = 5;
        String jkt = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String targetPath = "/api/v1/payments/replay-race-" + UUID.randomUUID();
        String targetUri = "http://localhost:" + gatewayPort + targetPath;
        String jti = "jti-race-" + UUID.randomUUID();
        String proof = signDpopProof(clientKeyA, "GET", targetUri, accessToken, jti);

        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                tasks.add(() -> {
                    WebTestClient client = WebTestClient.bindToServer()
                            .baseUrl("http://localhost:" + gatewayPort)
                            .build();
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    EntityExchangeResult<byte[]> result = client.get()
                            .uri(targetPath)
                            .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                            .header("DPoP", proof)
                            .exchange()
                            .expectBody()
                            .returnResult();
                    return result.getStatus().value();
                });
            }

            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(pool.submit(task));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int okCount = 0;
            int unauthorizedCount = 0;
            for (Future<Integer> future : futures) {
                int status = future.get(10, TimeUnit.SECONDS);
                if (status == 200) {
                    okCount++;
                } else if (status == 401) {
                    unauthorizedCount++;
                }
            }

            assertThat(okCount).isEqualTo(1);
            assertThat(unauthorizedCount).isEqualTo(concurrency - 1);

            List<AuditEvent> replayEvents = auditEventRepository.find(null, null, "DPOP_REPLAY_DETECTED").stream()
                    .filter(e -> jti.equals(e.getData().get("jti")))
                    .toList();
            assertThat(replayEvents).hasSize(concurrency - 1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void scenarioSameJtiAcrossDifferentKeyThumbprintsIsIsolatedAndAccepted() throws Exception {
        String jktA = clientKeyA.toPublicJWK().computeThumbprint("SHA-256").toString();
        String jktB = clientKeyB.toPublicJWK().computeThumbprint("SHA-256").toString();
        String tokenA = mintAccessToken(jktA);
        String tokenB = mintAccessToken(jktB);
        String targetPath = "/api/v1/accounts/replay-isolation-" + UUID.randomUUID();
        String targetUri = "http://localhost:" + gatewayPort + targetPath;
        String sharedJti = "shared-jti-" + UUID.randomUUID();

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gatewayPort)
                .build();

        client.get()
                .uri(targetPath)
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + tokenA)
                .header("DPoP", signDpopProof(clientKeyA, "GET", targetUri, tokenA, sharedJti))
                .exchange()
                .expectStatus().isOk();

        client.get()
                .uri(targetPath)
                .header(HttpHeaders.AUTHORIZATION, "DPoP " + tokenB)
                .header("DPoP", signDpopProof(clientKeyB, "GET", targetUri, tokenB, sharedJti))
                .exchange()
                .expectStatus().isOk();
    }

    private static String mintAccessToken(String jkt) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("cust-replay-1")
                .issuer("https://issuer.example.test/oauth2")
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("scope", List.of("payments", "accounts"))
                .claim("cnf", Map.of("jkt", jkt))
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(authServerKey.getKeyID()).build(),
                claims
        );
        jwt.sign(new RSASSASigner(authServerKey));
        return jwt.serialize();
    }

    private static String signDpopProof(ECKey key, String htm, String htu, String accessToken, String jti)
            throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(accessToken.getBytes(StandardCharsets.US_ASCII));
        String ath = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256)
                        .type(new JOSEObjectType("dpop+jwt"))
                        .jwk(key.toPublicJWK())
                        .build(),
                new JWTClaimsSet.Builder()
                        .jwtID(jti)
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
