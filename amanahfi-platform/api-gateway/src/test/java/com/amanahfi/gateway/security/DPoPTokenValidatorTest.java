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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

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
