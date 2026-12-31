package com.amanahfi.gateway.security;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.actuate.audit.listener.AuditApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locked RED-first RFC 9449 & FAPI 2.0 DPoP Conformance Test Suite (ST-006 / ELMS-8).
 * Committed read-only (chmod 444) prior to GREEN implementation and run in CI by {@code dpop-conformance}.
 */
@Tag("dpop-conformance")
@DisplayName("RFC 9449 DPoP Conformance Test Suite (ST-006)")
class DpopRfc9449ConformanceTest {

    private static final String BASE_URL = "https://gateway.example.test";
    private static final Instant FIXED_NOW = Instant.parse("2026-12-30T12:00:00Z");

    private static ECKey ecP256Key;
    private static ECKey ecP384Key;
    private static ECKey ecP521Key;
    private static ECKey otherEcP256Key;
    private static RSAKey rsaKey;
    private static RSAKey authServerKey;

    @BeforeAll
    static void generateConformanceKeys() throws Exception {
        ecP256Key = new ECKeyGenerator(Curve.P_256).keyID("conf-es256").generate();
        ecP384Key = new ECKeyGenerator(Curve.P_384).keyID("conf-es384").generate();
        ecP521Key = new ECKeyGenerator(Curve.P_521).keyID("conf-es512").generate();
        otherEcP256Key = new ECKeyGenerator(Curve.P_256).keyID("conf-other-es256").generate();
        rsaKey = new RSAKeyGenerator(2048).keyID("conf-rsa").generate();
        authServerKey = new RSAKeyGenerator(2048).keyID("conf-issuer").generate();
    }

    @Test
    @DisplayName("RFC 9449 §4.2: accepts ES256, ES384, ES512, RS256, and PS256 asymmetric proofs")
    void acceptsAllSupportedAsymmetricAlgorithms() throws Exception {
        DPoPTokenValidator validator = newValidator();
        record AlgCase(JWK key, JWSAlgorithm alg) {}
        List<AlgCase> cases = List.of(
                new AlgCase(ecP256Key, JWSAlgorithm.ES256),
                new AlgCase(ecP384Key, JWSAlgorithm.ES384),
                new AlgCase(ecP521Key, JWSAlgorithm.ES512),
                new AlgCase(rsaKey, JWSAlgorithm.RS256),
                new AlgCase(rsaKey, JWSAlgorithm.PS256)
        );

        for (AlgCase c : cases) {
            String jkt = c.key().toPublicJWK().computeThumbprint("SHA-256").toString();
            String accessToken = mintAccessToken(jkt);
            String proof = signProof(c.key(), c.alg(), "dpop+jwt", c.key().toPublicJWK(),
                    "GET", BASE_URL + "/api/v1/payments/alg", FIXED_NOW, sha256Base64Url(accessToken), null);

            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get(BASE_URL + "/api/v1/payments/alg").build());

            DPoPTokenValidator.DPoPValidationResult result = validator
                    .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                    .block();

            assertThat(result).as("algorithm %s", c.alg()).isNotNull();
            assertThat(result.isValid()).as("algorithm %s should be valid", c.alg()).isTrue();
            assertThat(result.getJktThumbprint()).isEqualTo(jkt);
        }
    }

    @Test
    @DisplayName("RFC 9449 §4.2: rejects unsigned alg=none DPoP proof")
    void rejectsAlgNoneProof() throws Exception {
        DPoPTokenValidator validator = newValidator();
        String accessToken = mintAccessToken(ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString());
        PlainJWT unsigned = new PlainJWT(new JWTClaimsSet.Builder()
                .jwtID(UUID.randomUUID().toString())
                .claim("htm", "GET")
                .claim("htu", BASE_URL + "/api/v1/payments")
                .issueTime(Date.from(FIXED_NOW))
                .claim("ath", sha256Base64Url(accessToken))
                .build());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(BASE_URL + "/api/v1/payments").build());

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(unsigned.serialize(), "DPoP " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isFalse();
    }

    @Test
    @DisplayName("RFC 9449 §4.2: rejects symmetric HS256 DPoP proof")
    void rejectsSymmetricHs256Proof() throws Exception {
        DPoPTokenValidator validator = newValidator();
        String accessToken = mintAccessToken(ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString());
        SignedJWT hs256 = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256)
                        .type(new JOSEObjectType("dpop+jwt"))
                        .jwk(ecP256Key.toPublicJWK())
                        .build(),
                new JWTClaimsSet.Builder()
                        .jwtID(UUID.randomUUID().toString())
                        .claim("htm", "GET")
                        .claim("htu", BASE_URL + "/api/v1/payments")
                        .issueTime(Date.from(FIXED_NOW))
                        .claim("ath", sha256Base64Url(accessToken))
                        .build());
        hs256.sign(new MACSigner("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8)));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(BASE_URL + "/api/v1/payments").build());

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(hs256.serialize(), "DPoP " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isFalse();
        assertThat(result.getErrorMessage()).containsIgnoringCase("algorithm");
    }

    @Test
    @DisplayName("RFC 9449 §4.2: rejects wrong typ header and private key material in jwk header")
    void rejectsWrongTypAndPrivateKeyMaterialInJwk() throws Exception {
        DPoPTokenValidator validator = newValidator();
        String jkt = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(BASE_URL + "/api/v1/payments").build());

        String wrongTypProof = signProof(ecP256Key, JWSAlgorithm.ES256, "JWT", ecP256Key.toPublicJWK(),
                "GET", BASE_URL + "/api/v1/payments", FIXED_NOW, sha256Base64Url(accessToken), null);
        DPoPTokenValidator.DPoPValidationResult wrongTyp = validator
                .validateDPoPToken(wrongTypProof, "DPoP " + accessToken, exchange)
                .block();
        assertThat(wrongTyp).isNotNull();
        assertThat(wrongTyp.isValid()).isFalse();
        assertThat(wrongTyp.getErrorMessage()).containsIgnoringCase("typ");

        String ath = sha256Base64Url(accessToken);
        String privateJwkHeaderJson = "{\"alg\":\"ES256\",\"typ\":\"dpop+jwt\",\"jwk\":" + ecP256Key.toJSONString() + "}";
        String privateJwkPayloadJson = "{\"jti\":\"" + UUID.randomUUID() + "\",\"htm\":\"GET\","
                + "\"htu\":\"" + BASE_URL + "/api/v1/payments\",\"iat\":"
                + FIXED_NOW.getEpochSecond() + ",\"ath\":\"" + ath + "\"}";
        String signingInput = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(privateJwkHeaderJson.getBytes(StandardCharsets.UTF_8))
                + "."
                + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(privateJwkPayloadJson.getBytes(StandardCharsets.UTF_8));
        String privateSig = new ECDSASigner(ecP256Key)
                .sign(new JWSHeader.Builder(JWSAlgorithm.ES256).build(), signingInput.getBytes(StandardCharsets.US_ASCII))
                .toString();
        String privateJwkProof = signingInput + "." + privateSig;
        DPoPTokenValidator.DPoPValidationResult privateJwk = validator
                .validateDPoPToken(privateJwkProof, "DPoP " + accessToken, exchange)
                .block();
        assertThat(privateJwk).isNotNull();
        assertThat(privateJwk.isValid()).isFalse();
        assertThat(privateJwk.getErrorMessage()).containsIgnoringCase("private");
    }

    @Test
    @DisplayName("RFC 9449 §4.3(1): rejects request containing more than one DPoP HTTP header")
    void rejectsMultipleDpopHeaders() throws Exception {
        DPoPTokenValidator validator = newValidator();
        DPoPValidationFilter filter = new DPoPValidationFilter(validator, new DPoPProperties(), fixedClock());
        String jkt = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String proof1 = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", BASE_URL + "/api/v1/payments/multi", FIXED_NOW, sha256Base64Url(accessToken), null);
        String proof2 = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", BASE_URL + "/api/v1/payments/multi", FIXED_NOW, sha256Base64Url(accessToken), null);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(BASE_URL + "/api/v1/payments/multi")
                        .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                        .header("DPoP", proof1, proof2)
                        .build());

        filter.filter(exchange, current -> Mono.error(new AssertionError("Multiple DPoP headers must be rejected")))
                .block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .contains("error=\"invalid_dpop_proof\"")
                .containsIgnoringCase("multiple");
        assertThat(exchange.getResponse().getHeaders().getFirst("DPoP-Nonce")).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "PATCH", "DELETE"})
    @DisplayName("RFC 9449 §4.2: accepts matching HTTP method across GET/POST/PUT/PATCH/DELETE")
    void acceptsMatchingHttpMethods(String method) throws Exception {
        DPoPTokenValidator validator = newValidator();
        String jkt = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String uri = BASE_URL + "/api/v1/payments/method-" + method.toLowerCase();
        String proof = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                method, uri, FIXED_NOW, sha256Base64Url(accessToken), null);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.method(HttpMethod.valueOf(method), uri).build());

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isTrue();
    }

    @Test
    @DisplayName("RFC 9449 §4.2: rejects htu claim containing query string or fragment")
    void rejectsHtuContainingQueryOrFragment() throws Exception {
        DPoPTokenValidator validator = newValidator();
        String jkt = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(BASE_URL + "/api/v1/payments/123?page=2").build());

        for (String badHtu : List.of(
                BASE_URL + "/api/v1/payments/123?page=2",
                BASE_URL + "/api/v1/payments/123#section",
                BASE_URL + "/api/v1/payments/123?page=2#section")) {
            String proof = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                    "GET", badHtu, FIXED_NOW, sha256Base64Url(accessToken), null);

            DPoPTokenValidator.DPoPValidationResult result = validator
                    .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                    .block();

            assertThat(result).as("htu=%s", badHtu).isNotNull();
            assertThat(result.isValid()).as("htu=%s must be rejected", badHtu).isFalse();
            assertThat(result.getErrorMessage()).containsIgnoringCase("htu");
        }
    }

    @Test
    @DisplayName("RFC 9449 §4.3(9): normalizes scheme, host case, and default port while ignoring request query")
    void normalizesDefaultPortAndSchemeCaseAndIgnoresRequestQuery() throws Exception {
        DPoPTokenValidator validator = newValidator();
        String jkt = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String proof = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", "HTTPS://GATEWAY.EXAMPLE.TEST:443/api/v1/accounts/ACC-1",
                FIXED_NOW, sha256Base64Url(accessToken), null);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/accounts/ACC-1?limit=10").build());

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isTrue();
    }

    @Test
    @DisplayName("RFC 9449 §7.1: rejects missing ath, wrong ath, cnf.jkt mismatch, and Basic auth scheme")
    void enforcesStrictAccessTokenBinding() throws Exception {
        DPoPTokenValidator validator = newValidator();
        String jktA = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jktA);
        String uri = BASE_URL + "/api/v1/payments/bind";
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(uri).build());

        String noAth = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW, null, null);
        assertThat(validator.validateDPoPToken(noAth, "DPoP " + accessToken, exchange).block().isValid()).isFalse();

        String wrongAth = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW, sha256Base64Url("different-token"), null);
        assertThat(validator.validateDPoPToken(wrongAth, "DPoP " + accessToken, exchange).block().isValid()).isFalse();

        String keyBProof = signProof(otherEcP256Key, JWSAlgorithm.ES256, "dpop+jwt", otherEcP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW, sha256Base64Url(accessToken), null);
        assertThat(validator.validateDPoPToken(keyBProof, "DPoP " + accessToken, exchange).block().isValid()).isFalse();

        String validProof = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW, sha256Base64Url(accessToken), null);
        assertThat(validator.validateDPoPToken(validProof, "Basic dXNlcjpwYXNz", exchange).block().isValid()).isFalse();
    }

    @Test
    @DisplayName("RFC 9449 §11: rejects replayed (jkt, jti), expired iat, and future iat proofs")
    void enforcesReplayAndFreshnessWindow() throws Exception {
        DPoPTokenValidator validator = newValidator();
        String jkt = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String uri = BASE_URL + "/api/v1/payments/replay";
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(uri).build());

        String proof = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW, sha256Base64Url(accessToken), null);
        assertThat(validator.validateDPoPToken(proof, "DPoP " + accessToken, exchange).block().isValid()).isTrue();
        DPoPTokenValidator.DPoPValidationResult replay = validator
                .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                .block();
        assertThat(replay).isNotNull();
        assertThat(replay.isValid()).isFalse();
        assertThat(replay.getErrorMessage()).containsIgnoringCase("replay");

        String expiredProof = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW.minusSeconds(120), sha256Base64Url(accessToken), null);
        assertThat(validator.validateDPoPToken(expiredProof, "DPoP " + accessToken, exchange).block().isValid())
                .isFalse();

        String futureProof = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW.plusSeconds(120), sha256Base64Url(accessToken), null);
        assertThat(validator.validateDPoPToken(futureProof, "DPoP " + accessToken, exchange).block().isValid())
                .isFalse();
    }

    @Test
    @DisplayName("RFC 9449 §9: enforces server-issued DPoP-Nonce challenge and rotates nonce on success")
    void enforcesServerIssuedNonceChallengeAndRotation() throws Exception {
        DPoPProperties props = new DPoPProperties();
        props.setRequireNonce(true);
        props.setNonceSecret("conformance-test-nonce-secret");
        props.setNonceTtl(Duration.ofSeconds(300));

        DPoPTokenValidator validator = new DPoPTokenValidator(props, fixedClock());
        DPoPValidationFilter filter = new DPoPValidationFilter(validator, props, fixedClock());

        String jkt = ecP256Key.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = mintAccessToken(jkt);
        String uri = BASE_URL + "/api/v1/payments/nonce";

        String proofWithoutNonce = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW, sha256Base64Url(accessToken), null);
        MockServerWebExchange firstExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(uri)
                        .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                        .header("DPoP", proofWithoutNonce)
                        .build());

        filter.filter(firstExchange, current -> Mono.error(new AssertionError("Missing nonce must be rejected")))
                .block();

        assertThat(firstExchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        String issuedNonce = firstExchange.getResponse().getHeaders().getFirst("DPoP-Nonce");
        assertThat(issuedNonce).isNotBlank();

        String proofWithNonce = signProof(ecP256Key, JWSAlgorithm.ES256, "dpop+jwt", ecP256Key.toPublicJWK(),
                "GET", uri, FIXED_NOW, sha256Base64Url(accessToken), issuedNonce);
        MockServerWebExchange secondExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(uri)
                        .header(HttpHeaders.AUTHORIZATION, "DPoP " + accessToken)
                        .header("DPoP", proofWithNonce)
                        .build());

        AtomicReference<String> downstreamJkt = new AtomicReference<>();
        filter.filter(secondExchange, current -> {
            downstreamJkt.set(current.getRequest().getHeaders().getFirst("X-DPoP-JKT"));
            return current.getResponse().setComplete();
        }).block();

        assertThat(downstreamJkt.get()).isEqualTo(jkt);
        assertThat(secondExchange.getResponse().getHeaders().getFirst("DPoP-Nonce"))
                .isNotBlank()
                .isNotEqualTo(issuedNonce);
    }

    @Test
    @DisplayName("Defense-in-depth: strips forged X-DPoP-* headers and emits audit event + metric on rejection")
    void stripsForgedHeadersAndEmitsAuditAndMetricsOnRejection() {
        DPoPTokenValidator validator = newValidator();
        List<AuditApplicationEvent> auditEvents = new ArrayList<>();
        ApplicationEventPublisher publisher = event -> {
            if (event instanceof AuditApplicationEvent auditEvent) {
                auditEvents.add(auditEvent);
            }
        };
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        DPoPValidationFilter filter = new DPoPValidationFilter(
                validator, new DPoPProperties(), fixedClock(), publisher, meterRegistry);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(BASE_URL + "/api/v1/payments/audit")
                        .header("X-DPoP-JKT", "attacker-jkt")
                        .header("X-DPoP-Validated", "true")
                        .build());

        filter.filter(exchange, current -> Mono.error(new AssertionError("Missing DPoP must be rejected")))
                .block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(auditEvents).hasSize(1);
        assertThat(auditEvents.get(0).getAuditEvent().getType()).isEqualTo("DPOP_VALIDATION_FAILED");
        Counter counter = meterRegistry.find("gateway.dpop.validation.failures").counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }

    private static Clock fixedClock() {
        return Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    }

    private static DPoPTokenValidator newValidator() {
        return new DPoPTokenValidator(new DPoPProperties(), fixedClock());
    }

    private static String mintAccessToken(String jkt) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("conformance-client")
                .issuer("https://issuer.example.test/oauth2")
                .issueTime(Date.from(FIXED_NOW))
                .expirationTime(Date.from(FIXED_NOW.plusSeconds(300)))
                .claim("scope", List.of("payments", "accounts"))
                .claim("cnf", Map.of("jkt", jkt))
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(authServerKey.getKeyID()).build(),
                claims);
        jwt.sign(new RSASSASigner(authServerKey));
        return jwt.serialize();
    }

    private static String signProof(
            JWK signingKey,
            JWSAlgorithm alg,
            String typ,
            JWK headerJwk,
            String htm,
            String htu,
            Instant iat,
            String ath,
            String nonce) throws Exception {
        JWTClaimsSet.Builder claimsBuilder = new JWTClaimsSet.Builder()
                .jwtID(UUID.randomUUID().toString())
                .claim("htm", htm)
                .claim("htu", htu)
                .issueTime(Date.from(iat));
        if (ath != null) {
            claimsBuilder.claim("ath", ath);
        }
        if (nonce != null) {
            claimsBuilder.claim("nonce", nonce);
        }

        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(alg)
                        .type(new JOSEObjectType(typ))
                        .jwk(headerJwk)
                        .build(),
                claimsBuilder.build());

        JWSSigner signer = signingKey instanceof ECKey ec
                ? new ECDSASigner(ec)
                : new RSASSASigner((RSAKey) signingKey);
        jwt.sign(signer);
        return jwt.serialize();
    }

    private static String sha256Base64Url(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
}
