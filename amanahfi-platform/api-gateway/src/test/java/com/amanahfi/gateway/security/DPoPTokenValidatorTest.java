package com.amanahfi.gateway.security;

import com.nimbusds.jose.JOSEException;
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
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class DPoPTokenValidatorTest {

    private static ECKey ecKey;
    private static ECKey otherEcKey;
    private static RSAKey rsaKey;
    private static RSAKey tokenIssuerKey;

    private final DPoPTokenValidator validator = new DPoPTokenValidator();

    @BeforeAll
    static void initKeys() throws Exception {
        ecKey = new ECKeyGenerator(Curve.P_256).keyID("ec-client-1").generate();
        otherEcKey = new ECKeyGenerator(Curve.P_256).keyID("ec-client-2").generate();
        rsaKey = new RSAKeyGenerator(2048).keyID("rsa-client-1").generate();
        tokenIssuerKey = new RSAKeyGenerator(2048).keyID("issuer-1").generate();
    }

    @Test
    void acceptsValidEs256ProofWithDpopSchemeAndMatchingCnfJkt() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String proof = signDpopProof(
                ecKey,
                JWSAlgorithm.ES256,
                "dpop+jwt",
                ecKey.toPublicJWK(),
                "GET",
                "https://gateway.example.test/api/v1/payments/123",
                Instant.now(),
                sha256Base64Url(accessToken),
                UUID.randomUUID().toString()
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/123?page=1").build()
        );

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isTrue();
    }

    @Test
    void acceptsValidRs256ProofWithBearerSchemeAndMatchingCnfJkt() throws Exception {
        String jkt = rsaKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String proof = signDpopProof(
                rsaKey,
                JWSAlgorithm.RS256,
                "dpop+jwt",
                rsaKey.toPublicJWK(),
                "POST",
                "https://gateway.example.test/api/v1/loans",
                Instant.now(),
                sha256Base64Url(accessToken),
                UUID.randomUUID().toString()
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("https://gateway.example.test/api/v1/loans").build()
        );

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(proof, "Bearer " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isTrue();
    }

    @Test
    void rejectsProofWithTamperedSignature() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String proof = signDpopProof(
                ecKey,
                JWSAlgorithm.ES256,
                "dpop+jwt",
                ecKey.toPublicJWK(),
                "GET",
                "https://gateway.example.test/api/v1/payments/123",
                Instant.now(),
                sha256Base64Url(accessToken),
                UUID.randomUUID().toString()
        );
        String[] parts = proof.split("\\.");
        String forged = parts[0] + "." + parts[1] + ".AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/123").build()
        );

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(forged, "DPoP " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isFalse();
        assertThat(result.getErrorMessage()).containsIgnoringCase("signature");
    }

    @Test
    void rejectsProofSignedByWrongKey() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        // Header claims ecKey, but signed by otherEcKey
        String proof = signDpopProof(
                otherEcKey,
                JWSAlgorithm.ES256,
                "dpop+jwt",
                ecKey.toPublicJWK(),
                "GET",
                "https://gateway.example.test/api/v1/payments/123",
                Instant.now(),
                sha256Base64Url(accessToken),
                UUID.randomUUID().toString()
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/123").build()
        );

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(proof, "Bearer " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isFalse();
        assertThat(result.getErrorMessage()).containsIgnoringCase("signature");
    }

    @Test
    void rejectsUnsignedAlgNoneAndSymmetricHs256Proofs() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);

        String headerNone = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"dpop+jwt\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("{\"jti\":\"id-1\",\"htm\":\"GET\",\"htu\":\"https://gateway.example.test/api/v1/payments\",\"iat\":"
                        + Instant.now().getEpochSecond() + ",\"ath\":\"" + ath + "\"}")
                        .getBytes(StandardCharsets.UTF_8));
        String algNoneProof = headerNone + "." + payload + ".";

        SignedJWT hsJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256)
                        .type(new JOSEObjectType("dpop+jwt"))
                        .jwk(ecKey.toPublicJWK())
                        .build(),
                new JWTClaimsSet.Builder()
                        .jwtID(UUID.randomUUID().toString())
                        .claim("htm", "GET")
                        .claim("htu", "https://gateway.example.test/api/v1/payments")
                        .issueTime(Date.from(Instant.now()))
                        .claim("ath", ath)
                        .build()
        );
        hsJwt.sign(new MACSigner("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8)));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments").build()
        );

        assertThat(validator.validateDPoPToken(algNoneProof, "Bearer " + accessToken, exchange).block().isValid())
                .isFalse();
        assertThat(validator.validateDPoPToken(hsJwt.serialize(), "Bearer " + accessToken, exchange).block().isValid())
                .isFalse();
    }

    @Test
    void rejectsInvalidTypHeaderAndMissingOrPrivateJwk() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);

        String wrongTyp = signDpopProof(
                ecKey,
                JWSAlgorithm.ES256,
                "JWT",
                ecKey.toPublicJWK(),
                "GET",
                "https://gateway.example.test/api/v1/payments",
                Instant.now(),
                ath,
                UUID.randomUUID().toString()
        );
        String missingJwk = signDpopProof(
                ecKey,
                JWSAlgorithm.ES256,
                "dpop+jwt",
                null,
                "GET",
                "https://gateway.example.test/api/v1/payments",
                Instant.now(),
                ath,
                UUID.randomUUID().toString()
        );
        String privateJwkHeaderJson = "{\"alg\":\"ES256\",\"typ\":\"dpop+jwt\",\"jwk\":" + ecKey.toJSONString() + "}";
        String privateJwkPayloadJson = "{\"jti\":\"" + UUID.randomUUID() + "\",\"htm\":\"GET\","
                + "\"htu\":\"https://gateway.example.test/api/v1/payments\",\"iat\":"
                + Instant.now().getEpochSecond() + ",\"ath\":\"" + ath + "\"}";
        String signingInput = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(privateJwkHeaderJson.getBytes(StandardCharsets.UTF_8))
                + "."
                + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(privateJwkPayloadJson.getBytes(StandardCharsets.UTF_8));
        String privateSig = new ECDSASigner(ecKey)
                .sign(new JWSHeader.Builder(JWSAlgorithm.ES256).build(), signingInput.getBytes(StandardCharsets.US_ASCII))
                .toString();
        String privateJwk = signingInput + "." + privateSig;

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments").build()
        );

        assertThat(validator.validateDPoPToken(wrongTyp, "Bearer " + accessToken, exchange).block().isValid()).isFalse();
        assertThat(validator.validateDPoPToken(missingJwk, "Bearer " + accessToken, exchange).block().isValid()).isFalse();
        assertThat(validator.validateDPoPToken(privateJwk, "Bearer " + accessToken, exchange).block().isValid()).isFalse();
    }

    @Test
    void rejectsWhenCnfJktDoesNotMatchProofThumbprint() throws Exception {
        String boundToOtherKey = otherEcKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(boundToOtherKey);
        String proof = signDpopProof(
                ecKey,
                JWSAlgorithm.ES256,
                "dpop+jwt",
                ecKey.toPublicJWK(),
                "GET",
                "https://gateway.example.test/api/v1/payments",
                Instant.now(),
                sha256Base64Url(accessToken),
                UUID.randomUUID().toString()
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments").build()
        );

        DPoPTokenValidator.DPoPValidationResult result = validator
                .validateDPoPToken(proof, "Bearer " + accessToken, exchange)
                .block();

        assertThat(result).isNotNull();
        assertThat(result.isValid()).isFalse();
        assertThat(result.getErrorMessage()).containsIgnoringCase("binding");
    }

    @Test
    void rejectsExpiredAndFutureProofsAndMethodOrUriMismatches() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);

        String expired = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments",
                Instant.now().minusSeconds(180), ath, UUID.randomUUID().toString());
        String future = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments",
                Instant.now().plusSeconds(180), ath, UUID.randomUUID().toString());
        String wrongMethod = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "POST", "https://gateway.example.test/api/v1/payments",
                Instant.now(), ath, UUID.randomUUID().toString());
        String wrongUri = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/accounts",
                Instant.now(), ath, UUID.randomUUID().toString());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments").build()
        );

        assertThat(validator.validateDPoPToken(expired, "DPoP " + accessToken, exchange).block().isValid()).isFalse();
        assertThat(validator.validateDPoPToken(future, "DPoP " + accessToken, exchange).block().isValid()).isFalse();
        assertThat(validator.validateDPoPToken(wrongMethod, "DPoP " + accessToken, exchange).block().isValid()).isFalse();
        assertThat(validator.validateDPoPToken(wrongUri, "DPoP " + accessToken, exchange).block().isValid()).isFalse();
    }

    @Test
    void normalizesDefaultPortsForwardedHeadersAndPublicBaseUrl() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);

        String proofDefaultPort = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://api.example.test/api/v1/accounts",
                Instant.now(), ath, UUID.randomUUID().toString());

        MockServerWebExchange forwardedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://internal-gw:8080/api/v1/accounts")
                        .header("X-Forwarded-Proto", "HTTPS")
                        .header("X-Forwarded-Host", "API.EXAMPLE.TEST:443")
                        .build());

        // Default validator must NOT trust X-Forwarded-* headers unless explicitly configured
        assertThat(validator.validateDPoPToken(proofDefaultPort, "DPoP " + accessToken, forwardedExchange)
                .block().isValid()).isFalse();

        DPoPProperties configuredProps = new DPoPProperties();
        configuredProps.setPublicBaseUrl("https://public.example.test/gateway");
        configuredProps.setRequireNonce(true);
        DPoPTokenValidator configuredValidator = new DPoPTokenValidator(configuredProps);

        String proofNoNonce = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://public.example.test/gateway/api/v1/accounts",
                Instant.now(), ath, UUID.randomUUID().toString());
        assertThat(configuredValidator.validateDPoPToken(proofNoNonce, "DPoP " + accessToken, forwardedExchange)
                .block().isValid()).isFalse();

        // Client-invented nonce must be rejected when requireNonce=true
        SignedJWT proofWithForgedNonce = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(ecKey.toPublicJWK()).build(),
                new JWTClaimsSet.Builder()
                        .jwtID(UUID.randomUUID().toString())
                        .claim("htm", "GET")
                        .claim("htu", "https://public.example.test/gateway/api/v1/accounts")
                        .issueTime(Date.from(Instant.now()))
                        .claim("ath", ath)
                        .claim("nonce", "srv-nonce-1")
                        .build());
        proofWithForgedNonce.sign(new ECDSASigner(ecKey));
        assertThat(configuredValidator.validateDPoPToken(proofWithForgedNonce.serialize(), "DPoP " + accessToken, forwardedExchange)
                .block().isValid()).isFalse();

        // Server-issued HMAC nonce must be accepted
        String serverNonce = configuredValidator.generateDPoPNonce();
        SignedJWT proofWithServerNonce = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(ecKey.toPublicJWK()).build(),
                new JWTClaimsSet.Builder()
                        .jwtID(UUID.randomUUID().toString())
                        .claim("htm", "GET")
                        .claim("htu", "https://public.example.test/gateway/api/v1/accounts")
                        .issueTime(Date.from(Instant.now()))
                        .claim("ath", ath)
                        .claim("nonce", serverNonce)
                        .build());
        proofWithServerNonce.sign(new ECDSASigner(ecKey));
        assertThat(configuredValidator.validateDPoPToken(proofWithServerNonce.serialize(), "DPoP " + accessToken, forwardedExchange)
                .block().isValid()).isTrue();
    }

    @Test
    void rejectsReplayedJtiWithinTtlWindowForSameKeyThumbprint() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);
        String sharedJti = UUID.randomUUID().toString();

        String proof = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments/replay-check",
                Instant.now(), ath, sharedJti);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/replay-check").build());

        DPoPTokenValidator.DPoPValidationResult first = validator
                .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                .block();
        assertThat(first).isNotNull();
        assertThat(first.isValid()).isTrue();

        DPoPTokenValidator.DPoPValidationResult replay = validator
                .validateDPoPToken(proof, "DPoP " + accessToken, exchange)
                .block();
        assertThat(replay).isNotNull();
        assertThat(replay.isValid()).isFalse();
        assertThat(replay.getErrorMessage()).containsIgnoringCase("replay");
    }

    @Test
    void allowsSameJtiAcrossDifferentKeyThumbprints() throws Exception {
        String jktA = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String jktB = otherEcKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String tokenA = signAccessToken(jktA);
        String tokenB = signAccessToken(jktB);
        String sharedJti = UUID.randomUUID().toString();

        String proofA = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments/key-scoped",
                Instant.now(), sha256Base64Url(tokenA), sharedJti);
        String proofB = signDpopProof(
                otherEcKey, JWSAlgorithm.ES256, "dpop+jwt", otherEcKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments/key-scoped",
                Instant.now(), sha256Base64Url(tokenB), sharedJti);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments/key-scoped").build());

        assertThat(validator.validateDPoPToken(proofA, "DPoP " + tokenA, exchange).block().isValid()).isTrue();
        assertThat(validator.validateDPoPToken(proofB, "DPoP " + tokenB, exchange).block().isValid()).isTrue();
    }

    @Test
    void trustsForwardedHeadersOnlyWhenExplicitlyEnabledAndProxyMatchesCidr() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);

        String proof = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://api.example.test/api/v1/accounts",
                Instant.now(), ath, UUID.randomUUID().toString());

        DPoPProperties trustedProps = new DPoPProperties();
        trustedProps.setTrustForwardedHeaders(true);
        trustedProps.setTrustedProxies(List.of("10.0.0.0/8"));
        DPoPTokenValidator trustedValidator = new DPoPTokenValidator(trustedProps);

        MockServerWebExchange trustedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://internal-gw:8080/api/v1/accounts")
                        .remoteAddress(new InetSocketAddress("10.20.30.40", 54321))
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "api.example.test")
                        .build());
        assertThat(trustedValidator.validateDPoPToken(proof, "DPoP " + accessToken, trustedExchange)
                .block().isValid()).isTrue();

        String untrustedProof = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://api.example.test/api/v1/accounts",
                Instant.now(), ath, UUID.randomUUID().toString());
        MockServerWebExchange untrustedExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://internal-gw:8080/api/v1/accounts")
                        .remoteAddress(new InetSocketAddress("203.0.113.5", 54321))
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "api.example.test")
                        .build());
        assertThat(trustedValidator.validateDPoPToken(untrustedProof, "DPoP " + accessToken, untrustedExchange)
                .block().isValid()).isFalse();
    }

    @Test
    void enforcesHmacNonceExpiryAndBoundedReplayCacheTtl() throws Exception {
        AtomicReference<Instant> currentInstant = new AtomicReference<>(Instant.parse("2026-12-05T12:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentInstant.get();
            }
        };

        DPoPProperties props = new DPoPProperties();
        props.setRequireNonce(true);
        props.setNonceSecret("shared-cluster-nonce-secret");
        props.setNonceTtl(Duration.ofSeconds(120));
        props.setMaxProofAge(Duration.ofSeconds(60));
        props.setClockSkew(Duration.ofSeconds(60));
        props.setMaxReplayCacheSize(2);

        InMemoryDPoPReplayCache cache = new InMemoryDPoPReplayCache(props);
        DPoPTokenValidator timedValidator = new DPoPTokenValidator(props, mutableClock, cache);

        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);

        String issuedNonce = timedValidator.generateDPoPNonce();
        String jti = UUID.randomUUID().toString();
        SignedJWT validProof = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType("dpop+jwt")).jwk(ecKey.toPublicJWK()).build(),
                new JWTClaimsSet.Builder()
                        .jwtID(jti)
                        .claim("htm", "GET")
                        .claim("htu", "https://gateway.example.test/api/v1/payments")
                        .issueTime(Date.from(currentInstant.get()))
                        .claim("ath", ath)
                        .claim("nonce", issuedNonce)
                        .build());
        validProof.sign(new ECDSASigner(ecKey));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments").build());

        assertThat(timedValidator.validateDPoPToken(validProof.serialize(), "DPoP " + accessToken, exchange)
                .block().isValid()).isTrue();

        // Advance 90s (< maxProofAge 60s + clockSkew 60s = 120s): replay cache still blocks
        currentInstant.set(Instant.parse("2026-12-05T12:01:30Z"));
        assertThat(cache.markIfUnused(jkt, jti, Duration.ofSeconds(120), currentInstant.get())).isFalse();

        // Advance past 120s TTL: replay cache entry expires and bounded capacity evicts cleanly
        currentInstant.set(Instant.parse("2026-12-05T12:02:01Z"));
        assertThat(cache.markIfUnused(jkt, jti, Duration.ofSeconds(120), currentInstant.get())).isTrue();
        assertThat(cache.markIfUnused(jkt, "jti-2", Duration.ofSeconds(120), currentInstant.get())).isTrue();
        assertThat(cache.markIfUnused(jkt, "jti-3", Duration.ofSeconds(120), currentInstant.get())).isTrue();
        assertThat(cache.size()).isLessThanOrEqualTo(2);

        // Nonce issued at 12:00:00 is expired at 12:02:01 (> 120s nonceTtl)
        assertThat(timedValidator.verifyDPoPNonce(issuedNonce)).isFalse();
    }

    @Test
    void rejectsMissingClaimsMalformedProofUnsupportedSchemeAndMissingCnf() throws Exception {
        String jkt = ecKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        String accessToken = signAccessToken(jkt);
        String ath = sha256Base64Url(accessToken);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://gateway.example.test/api/v1/payments").build());

        assertThat(validator.validateDPoPToken("not-a-jwt", "DPoP " + accessToken, exchange).block().isValid()).isFalse();
        assertThat(validator.validateDPoPToken(null, "DPoP " + accessToken, exchange).block().isMissing()).isTrue();

        String validProof = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments",
                Instant.now(), ath, UUID.randomUUID().toString());
        assertThat(validator.validateDPoPToken(validProof, "Basic dXNlcjpwYXNz", exchange).block().isValid()).isFalse();

        // Missing ath
        String missingAth = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments",
                Instant.now(), null, UUID.randomUUID().toString());
        assertThat(validator.validateDPoPToken(missingAth, "DPoP " + accessToken, exchange).block().isValid()).isFalse();

        // JWT access token without cnf claim
        SignedJWT unboundJwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(tokenIssuerKey.getKeyID()).build(),
                new JWTClaimsSet.Builder().subject("cust").issueTime(Date.from(Instant.now())).build());
        unboundJwt.sign(new RSASSASigner(tokenIssuerKey));
        String unboundToken = unboundJwt.serialize();
        String proofForUnbound = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments",
                Instant.now(), sha256Base64Url(unboundToken), UUID.randomUUID().toString());
        assertThat(validator.validateDPoPToken(proofForUnbound, "DPoP " + unboundToken, exchange).block().isValid()).isFalse();

        // Opaque token with valid ath succeeds
        String opaqueToken = "opaque-reference-token-123";
        String proofForOpaque = signDpopProof(
                ecKey, JWSAlgorithm.ES256, "dpop+jwt", ecKey.toPublicJWK(),
                "GET", "https://gateway.example.test/api/v1/payments",
                Instant.now(), sha256Base64Url(opaqueToken), UUID.randomUUID().toString());
        assertThat(validator.validateDPoPToken(proofForOpaque, "DPoP " + opaqueToken, exchange).block().isValid()).isTrue();
    }

    private static String signAccessToken(String jkt) throws JOSEException {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("cust-123")
                .issuer("https://auth.example.test/oauth2")
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("scope", "payments:write accounts:read")
                .claim("cnf", Map.of("jkt", jkt))
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(tokenIssuerKey.getKeyID()).build(),
                claims
        );
        jwt.sign(new RSASSASigner(tokenIssuerKey));
        return jwt.serialize();
    }

    private static String signDpopProof(
            JWK signingKey,
            JWSAlgorithm alg,
            String typ,
            JWK headerJwk,
            String htm,
            String htu,
            Instant iat,
            String ath,
            String jti
    ) throws JOSEException {
        JWSHeader.Builder headerBuilder = new JWSHeader.Builder(alg).type(new JOSEObjectType(typ));
        if (headerJwk != null) {
            headerBuilder.jwk(headerJwk);
        }
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .jwtID(jti)
                .claim("htm", htm)
                .claim("htu", htu)
                .issueTime(Date.from(iat))
                .claim("ath", ath)
                .build();
        SignedJWT jwt = new SignedJWT(headerBuilder.build(), claims);
        JWSSigner signer = signingKey instanceof ECKey ec
                ? new ECDSASigner(ec)
                : new RSASSASigner((RSAKey) signingKey);
        jwt.sign(signer);
        return jwt.serialize();
    }

    private static String sha256Base64Url(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    }
}
