package com.bank.parity.auth;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** RFC 9449 proofs as the svc-of-* filters check them: typ, public jwk, htm, htu, iat, jti, ath. */
class DpopProofTest {

    private final DpopKeys keys = new DpopKeys();

    @Test
    void keysAreStablePerActorAndP256() throws Exception {
        ECKey first = keys.keyFor("tpp");

        assertThat(keys.keyFor("tpp")).isSameAs(first);
        assertThat(keys.keyFor("other").getKeyID()).isNotEqualTo(first.getKeyID());
        assertThat(first.getCurve()).isEqualTo(Curve.P_256);
        assertThat(DpopKeys.thumbprint(first)).isEqualTo(first.computeThumbprint().toString());
    }

    @Test
    void proofCarriesTheClaimsTheServicesCheck() throws Exception {
        ECKey key = keys.keyFor("tpp");

        String proof = DpopProof.create(key, "get", "http://svc:8080/open-finance/v1/accounts?page=2#x", "the-token");

        SignedJWT jwt = SignedJWT.parse(proof);
        assertThat(jwt.getHeader().getType()).isEqualTo(new JOSEObjectType("dpop+jwt"));
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(jwt.getHeader().getJWK().isPrivate()).isFalse();
        assertThat(jwt.getHeader().getJWK().computeThumbprint()).isEqualTo(key.computeThumbprint());
        assertThat(jwt.verify(new ECDSAVerifier(key.toPublicJWK()))).isTrue();
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertThat(claims.getStringClaim("htm")).isEqualTo("GET");
        assertThat(claims.getStringClaim("htu")).isEqualTo("http://svc:8080/open-finance/v1/accounts");
        assertThat(claims.getIssueTime().toInstant()).isBetween(Instant.now().minusSeconds(5), Instant.now().plusSeconds(1));
        assertThat(claims.getJWTID()).isNotBlank();
        String ath = Base64URL.encode(MessageDigest.getInstance("SHA-256")
                .digest("the-token".getBytes(StandardCharsets.UTF_8))).toString();
        assertThat(claims.getStringClaim("ath")).isEqualTo(ath);
    }

    @Test
    void everyProofHasAFreshJti() throws Exception {
        ECKey key = keys.keyFor("tpp");

        String a = DpopProof.create(key, "POST", "http://svc/x", "t");
        String b = DpopProof.create(key, "POST", "http://svc/x", "t");

        assertThat(SignedJWT.parse(a).getJWTClaimsSet().getJWTID())
                .isNotEqualTo(SignedJWT.parse(b).getJWTClaimsSet().getJWTID());
    }

    @Test
    void tokenRequestProofsHaveNoAth() throws Exception {
        String proof = DpopProof.create(keys.keyFor("tpp"), "POST", "http://kc/token", null);

        assertThat(SignedJWT.parse(proof).getJWTClaimsSet().getClaim("ath")).isNull();
    }

    @Test
    void aServerNonceIsEchoedInTheProof() throws Exception {
        String proof = DpopProof.create(keys.keyFor("tpp"), "POST", "http://kc/token", null, "n-42");

        assertThat(SignedJWT.parse(proof).getJWTClaimsSet().getStringClaim("nonce")).isEqualTo("n-42");
        assertThat(SignedJWT.parse(DpopProof.create(keys.keyFor("tpp"), "POST", "http://kc/token", null))
                .getJWTClaimsSet().getClaim("nonce")).isNull();
    }
}
