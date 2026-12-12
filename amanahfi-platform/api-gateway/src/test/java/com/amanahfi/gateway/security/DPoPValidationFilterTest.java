package com.amanahfi.gateway.security;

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
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.audit.listener.AuditApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class DPoPValidationFilterTest {

    private static ECKey ecKey;
    private static RSAKey issuerKey;

    private final DPoPValidationFilter filter = new DPoPValidationFilter(new DPoPTokenValidator());

    @BeforeAll
    static void initKeys() throws Exception {
        ecKey = new ECKeyGenerator(Curve.P_256).keyID("ec-filter-1").generate();
        issuerKey = new RSAKeyGenerator(2048).keyID("issuer-filter-1").generate();
    }

    @Test
    void enforcesDpopOnProtectedAccountsAndLoansRoutes() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/accounts/ACC-001").build()
        );
        WebFilterChain chain = current -> Mono.error(new AssertionError("Chain should not execute without DPoP"));

        filter.filter(exchange, chain).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .startsWith("DPoP");
        assertThat(exchange.getResponse().getHeaders().getFirst("DPoP-Nonce")).isNotBlank();
    }

    @Test
    void stripsSpoofedThumbprintHeaderAndPropagatesVerifiedJkt() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String proof = signProof(
                "GET",
                "https://gateway.example.test/api/v1/payments/123",
                accessToken
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/123")
                        .header("Authorization", "DPoP " + accessToken)
                        .header("DPoP", proof)
                        .header("X-DPoP-JKT", "spoofed-jkt")
                        .build()
        );

        AtomicReference<String> forwardedJkt = new AtomicReference<>();
        AtomicReference<String> forwardedValidated = new AtomicReference<>();

        filter.filter(exchange, current -> {
            forwardedJkt.set(current.getRequest().getHeaders().getFirst("X-DPoP-JKT"));
            forwardedValidated.set(current.getRequest().getHeaders().getFirst("X-DPoP-Validated"));
            return current.getResponse().setComplete();
        }).block();

        assertThat(forwardedJkt.get()).isEqualTo(jkt);
        assertThat(forwardedValidated.get()).isEqualTo("true");
    }

    @Test
    void bypassesPublicHealthAndWellKnownRoutes() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/actuator/health").build()
        );
        AtomicReference<Boolean> called = new AtomicReference<>(false);

        filter.filter(exchange, current -> {
            called.set(true);
            return current.getResponse().setComplete();
        }).block();

        assertThat(called.get()).isTrue();
    }

    @Test
    void bypassesWhenDisabledOrOptionsPreflight() {
        DPoPProperties disabled = new DPoPProperties();
        disabled.setEnabled(false);
        DPoPValidationFilter disabledFilter = new DPoPValidationFilter(new DPoPTokenValidator(disabled), disabled);

        MockServerWebExchange protectedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments").build());
        AtomicReference<Boolean> calledWhenDisabled = new AtomicReference<>(false);
        disabledFilter.filter(protectedExchange, current -> {
            calledWhenDisabled.set(true);
            return current.getResponse().setComplete();
        }).block();
        assertThat(calledWhenDisabled.get()).isTrue();

        MockServerWebExchange optionsExchange = MockServerWebExchange.from(
                MockServerHttpRequest.options("https://gateway.example.test/api/v1/payments").build());
        AtomicReference<Boolean> calledOnOptions = new AtomicReference<>(false);
        filter.filter(optionsExchange, current -> {
            calledOnOptions.set(true);
            return current.getResponse().setComplete();
        }).block();
        assertThat(calledOnOptions.get()).isTrue();
    }

    @Test
    void stripsSpoofedDpopHeadersUnconditionallyAcrossPublicOptionsAndDisabledRoutes() {
        MockServerWebExchange healthExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/actuator/health")
                        .header("X-DPoP-JKT", "spoofed-jkt")
                        .header("X-DPoP-Validated", "true")
                        .build());
        AtomicReference<HttpHeaders> healthDownstreamHeaders = new AtomicReference<>();
        filter.filter(healthExchange, current -> {
            healthDownstreamHeaders.set(current.getRequest().getHeaders());
            return current.getResponse().setComplete();
        }).block();
        assertThat(healthDownstreamHeaders.get().containsHeader("X-DPoP-JKT")).isFalse();
        assertThat(healthDownstreamHeaders.get().containsHeader("X-DPoP-Validated")).isFalse();

        MockServerWebExchange optionsExchange = MockServerWebExchange.from(
                MockServerHttpRequest.options("https://gateway.example.test/api/v1/payments")
                        .header("X-DPoP-JKT", "spoofed-jkt")
                        .header("X-DPoP-Validated", "true")
                        .build());
        AtomicReference<HttpHeaders> optionsDownstreamHeaders = new AtomicReference<>();
        filter.filter(optionsExchange, current -> {
            optionsDownstreamHeaders.set(current.getRequest().getHeaders());
            return current.getResponse().setComplete();
        }).block();
        assertThat(optionsDownstreamHeaders.get().containsHeader("X-DPoP-JKT")).isFalse();
        assertThat(optionsDownstreamHeaders.get().containsHeader("X-DPoP-Validated")).isFalse();

        DPoPProperties disabled = new DPoPProperties();
        disabled.setEnabled(false);
        DPoPValidationFilter disabledFilter = new DPoPValidationFilter(new DPoPTokenValidator(disabled), disabled);
        MockServerWebExchange disabledExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments")
                        .header("X-DPoP-JKT", "spoofed-jkt")
                        .header("X-DPoP-Validated", "true")
                        .build());
        AtomicReference<HttpHeaders> disabledDownstreamHeaders = new AtomicReference<>();
        disabledFilter.filter(disabledExchange, current -> {
            disabledDownstreamHeaders.set(current.getRequest().getHeaders());
            return current.getResponse().setComplete();
        }).block();
        assertThat(disabledDownstreamHeaders.get().containsHeader("X-DPoP-JKT")).isFalse();
        assertThat(disabledDownstreamHeaders.get().containsHeader("X-DPoP-Validated")).isFalse();
    }

    @Test
    void normalizesPathsBeforeCheckingProtectedPrefixes() {
        for (String bypassAttempt : new String[]{
                "//api/v1/payments/123",
                "/public/../api/v1/payments/123",
                "/./api/v1/accounts/ACC-1",
                "/actuator/../api/v1/murabaha/contracts"
        }) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get("https://gateway.example.test" + bypassAttempt).build());
            filter.filter(exchange, current -> Mono.error(new AssertionError("Normalized path must enforce DPoP: " + bypassAttempt)))
                    .block();
            assertThat(exchange.getResponse().getStatusCode())
                    .as("Expected 401 for unnormalized path %s", bypassAttempt)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void publishesAuditApplicationEventAndMetricAndIssuesNonceHeaderWhenRequired() throws Exception {
        DPoPProperties props = new DPoPProperties();
        props.setRequireNonce(true);
        props.setNonceSecret("filter-test-secret");
        DPoPTokenValidator nonceValidator = new DPoPTokenValidator(props);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        List<AuditApplicationEvent> publishedEvents = new ArrayList<>();
        ApplicationEventPublisher publisher = new ApplicationEventPublisher() {
            @Override
            public void publishEvent(Object event) {
                if (event instanceof AuditApplicationEvent auditAppEvent) {
                    publishedEvents.add(auditAppEvent);
                }
            }
        };

        DPoPValidationFilter instrumentedFilter = new DPoPValidationFilter(
                nonceValidator, props, Clock.systemUTC(), publisher, registry);

        MockServerWebExchange missingProof = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/456").build());
        instrumentedFilter.filter(missingProof, current -> Mono.error(new AssertionError("Should reject"))).block();

        assertThat(missingProof.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(publishedEvents).hasSize(1);
        assertThat(publishedEvents.getFirst().getAuditEvent().getType()).isEqualTo("DPOP_VALIDATION_FAILED");
        assertThat(registry.get("gateway.dpop.validation.failures").counter().count()).isEqualTo(1.0);

        String serverNonce = missingProof.getResponse().getHeaders().getFirst("DPoP-Nonce");
        assertThat(nonceValidator.verifyDPoPNonce(serverNonce)).isTrue();

        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(accessToken.getBytes(StandardCharsets.US_ASCII));
        String ath = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        SignedJWT proofWithNonce = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(ecKey.toPublicJWK()).build(),
                new JWTClaimsSet.Builder()
                        .jwtID(UUID.randomUUID().toString())
                        .claim("htm", "GET")
                        .claim("htu", "https://gateway.example.test/api/v1/payments/456")
                        .issueTime(Date.from(Instant.now()))
                        .claim("ath", ath)
                        .claim("nonce", serverNonce)
                        .build());
        proofWithNonce.sign(new ECDSASigner(ecKey));

        MockServerWebExchange validExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/456")
                        .header("Authorization", "DPoP " + accessToken)
                        .header("DPoP", proofWithNonce.serialize())
                        .build());
        instrumentedFilter.filter(validExchange, current -> current.getResponse().setComplete()).block();

        String nextNonce = validExchange.getResponse().getHeaders().getFirst("DPoP-Nonce");
        assertThat(nonceValidator.verifyDPoPNonce(nextNonce)).isTrue();
    }

    private static String signAccessToken(String jkt) throws Exception {
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(issuerKey.getKeyID()).build(),
                new JWTClaimsSet.Builder()
                        .subject("cust-001")
                        .issueTime(Date.from(Instant.now()))
                        .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                        .claim("cnf", Map.of("jkt", jkt))
                        .build()
        );
        jwt.sign(new RSASSASigner(issuerKey));
        return jwt.serialize();
    }

    private static String signProof(String htm, String htu, String accessToken) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(accessToken.getBytes(StandardCharsets.US_ASCII));
        String ath = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256)
                        .type(new JOSEObjectType("dpop+jwt"))
                        .jwk(ecKey.toPublicJWK())
                        .build(),
                new JWTClaimsSet.Builder()
                        .jwtID(UUID.randomUUID().toString())
                        .claim("htm", htm)
                        .claim("htu", htu)
                        .issueTime(Date.from(Instant.now()))
                        .claim("ath", ath)
                        .build()
        );
        jwt.sign(new ECDSASigner(ecKey));
        return jwt.serialize();
    }
}
