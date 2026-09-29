package com.enterprise.openfinance.consentauthorization.support;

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
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mints FAPI 2.0 style DPoP-bound access tokens and DPoP proofs (RFC 9449) for API tests.
 * <p>
 * Every builder starts from a known-good value, so a negative test changes exactly one field. The default
 * access token is a TPP client's token ({@code azp} = {@link #TPP_CLIENT}); {@link #psuAccessToken(String)}
 * starts from the bank's first-party channel with an SCA {@code acr}. Keys are generated at runtime and each
 * proof gets a fresh {@code jti}: Spring Security keeps DPoP replay state in a JVM-wide cache shared by every
 * cached test context.
 */
public final class FapiTestTokens {

    public static final String AUDIENCE = "consent-api-test";
    public static final String REQUIRED_SCOPE = "consents";
    public static final String FIRST_PARTY_CLIENT = "consent-portal-test";
    public static final String TPP_CLIENT = "TPP-SEC-01";
    public static final String SCA_ACR = "urn:test:acr:sca";

    private static final long TOKEN_LIFETIME_SECONDS = 300;
    private static final JOSEObjectType DPOP_PROOF_TYPE = new JOSEObjectType("dpop+jwt");

    private final TestIssuerServer issuer;
    private final ECKey dpopKey;

    public FapiTestTokens(TestIssuerServer issuer) {
        this.issuer = issuer;
        this.dpopKey = newDpopKey();
    }

    public AccessToken accessToken() {
        return new AccessToken();
    }

    /**
     * A PSU token from the bank's first-party consent channel, authenticated with SCA.
     */
    public AccessToken psuAccessToken(String customerId) {
        return new AccessToken().authorizedParty(FIRST_PARTY_CLIENT).subject(customerId).acr(SCA_ACR);
    }

    public DpopProof proof(String method, String targetUri, String accessToken) {
        return new DpopProof(method, targetUri, accessToken);
    }

    public static ECKey newDpopKey() {
        return newDpopKey(Curve.P_256);
    }

    /**
     * An EC proof key on the given curve (P-256 for ES256, P-384 for ES384, P-521 for ES512).
     */
    public static ECKey newDpopKey(Curve curve) {
        try {
            return new ECKeyGenerator(curve).keyID(UUID.randomUUID().toString()).generate();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to generate a DPoP key", exception);
        }
    }

    /**
     * An RSA proof key, for the RS* and PS* proof algorithms.
     */
    public static RSAKey newRsaDpopKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to generate a DPoP key", exception);
        }
    }

    public final class AccessToken {
        private String issuerValue = issuer.issuer();
        private List<String> audience = List.of(AUDIENCE);
        private String scope = REQUIRED_SCOPE;
        private String subject = "CUST-SEC-001";
        private String authorizedParty = TPP_CLIENT;
        private String acr;
        private boolean dpopBound = true;
        private JWK confirmationKey = dpopKey;
        private JWSAlgorithm algorithm = JWSAlgorithm.PS256;
        private Instant expiresAt;
        private Instant notBefore;

        private AccessToken() {
        }

        public AccessToken issuer(String value) {
            this.issuerValue = value;
            return this;
        }

        public AccessToken audience(String value) {
            this.audience = List.of(value);
            return this;
        }

        public AccessToken scope(String value) {
            this.scope = value;
            return this;
        }

        public AccessToken subject(String value) {
            this.subject = value;
            return this;
        }

        public AccessToken authorizedParty(String value) {
            this.authorizedParty = value;
            return this;
        }

        public AccessToken acr(String value) {
            this.acr = value;
            return this;
        }

        public AccessToken algorithm(JWSAlgorithm value) {
            this.algorithm = value;
            return this;
        }

        /**
         * Sets {@code exp} and moves {@code iat} with it (five minutes earlier), so the token stays well-formed
         * ({@code iat} before {@code exp}) and only the expiry is under test.
         */
        public AccessToken expiresAt(Instant value) {
            this.expiresAt = value;
            return this;
        }

        public AccessToken notBefore(Instant value) {
            this.notBefore = value;
            return this;
        }

        /**
         * Binds the token ({@code cnf.jkt}) to another proof key, for proofs signed with a different key type.
         */
        public AccessToken confirmationKey(JWK value) {
            this.confirmationKey = value;
            return this;
        }

        /**
         * Omits the {@code cnf.jkt} confirmation, as a plain (not sender-constrained) bearer token would.
         */
        public AccessToken withoutDpopBinding() {
            this.dpopBound = false;
            return this;
        }

        /**
         * Signs with the issuer's RSA key using the configured algorithm (PS256 unless changed).
         */
        public String sign() {
            try {
                SignedJWT jwt = new SignedJWT(header(algorithm), claims());
                jwt.sign(new RSASSASigner(issuer.signingKey()));
                return jwt.serialize();
            } catch (JOSEException exception) {
                throw new IllegalStateException("Unable to sign the access token", exception);
            }
        }

        /**
         * Signs with HS256 and a random shared secret, as a confused or forged issuer would.
         */
        public String signWithHs256() {
            try {
                byte[] secret = new byte[32];
                new SecureRandom().nextBytes(secret);
                SignedJWT jwt = new SignedJWT(header(JWSAlgorithm.HS256), claims());
                jwt.sign(new MACSigner(secret));
                return jwt.serialize();
            } catch (JOSEException exception) {
                throw new IllegalStateException("Unable to sign the access token", exception);
            }
        }

        public String unsigned() {
            return new PlainJWT(claims()).serialize();
        }

        private JWSHeader header(JWSAlgorithm jwsAlgorithm) {
            return new JWSHeader.Builder(jwsAlgorithm)
                    .type(JOSEObjectType.JWT)
                    .keyID(issuer.signingKey().getKeyID())
                    .build();
        }

        private JWTClaimsSet claims() {
            Instant expiry = expiresAt != null ? expiresAt : Instant.now().plusSeconds(TOKEN_LIFETIME_SECONDS);
            Instant issued = expiry.minusSeconds(TOKEN_LIFETIME_SECONDS);
            try {
                return new JWTClaimsSet.Builder()
                        .issuer(issuerValue)
                        .audience(audience)
                        .subject(subject)
                        .claim("azp", authorizedParty)
                        .claim("scope", scope)
                        .claim("acr", acr)
                        .claim("cnf", dpopBound
                                ? Map.of("jkt", confirmationKey.toPublicJWK().computeThumbprint().toString())
                                : null)
                        .jwtID(UUID.randomUUID().toString())
                        .issueTime(Date.from(issued))
                        .expirationTime(Date.from(expiry))
                        .notBeforeTime(notBefore == null ? null : Date.from(notBefore))
                        .build();
            } catch (JOSEException exception) {
                throw new IllegalStateException("Unable to compute the DPoP key thumbprint", exception);
            }
        }
    }

    public final class DpopProof {
        private String method;
        private String targetUri;
        private final String accessToken;
        private JWK signingKey = dpopKey;
        private JWSAlgorithm algorithm = JWSAlgorithm.ES256;
        private Instant issuedAt;
        private String hashedAccessToken;
        private JOSEObjectType type = DPOP_PROOF_TYPE;
        private boolean withJti = true;

        private DpopProof(String method, String targetUri, String accessToken) {
            this.method = method;
            this.targetUri = targetUri;
            this.accessToken = accessToken;
        }

        public DpopProof method(String value) {
            this.method = value;
            return this;
        }

        public DpopProof targetUri(String value) {
            this.targetUri = value;
            return this;
        }

        public DpopProof signingKey(JWK value) {
            this.signingKey = value;
            return this;
        }

        /**
         * The proof's JWS algorithm (ES256 unless changed); it must suit the signing key's type and curve.
         */
        public DpopProof algorithm(JWSAlgorithm value) {
            this.algorithm = value;
            return this;
        }

        public DpopProof issuedAt(Instant value) {
            this.issuedAt = value;
            return this;
        }

        /**
         * Puts another access token's hash in {@code ath}, as a proof minted for a different token would carry.
         */
        public DpopProof boundTo(String otherAccessToken) {
            this.hashedAccessToken = otherAccessToken;
            return this;
        }

        public DpopProof type(String value) {
            this.type = new JOSEObjectType(value);
            return this;
        }

        public DpopProof withoutJti() {
            this.withJti = false;
            return this;
        }

        /**
         * The same claims as {@link #sign()} in an unsigned JWT ({@code alg: none}).
         */
        public String unsigned() {
            return new PlainJWT(claims()).serialize();
        }

        public String sign() {
            try {
                JWSHeader header = new JWSHeader.Builder(algorithm)
                        .type(type)
                        .jwk(signingKey.toPublicJWK())
                        .build();
                SignedJWT proof = new SignedJWT(header, claims());
                proof.sign(signer(signingKey));
                return proof.serialize();
            } catch (JOSEException exception) {
                throw new IllegalStateException("Unable to sign the DPoP proof", exception);
            }
        }

        private JWTClaimsSet claims() {
            return new JWTClaimsSet.Builder()
                    .jwtID(withJti ? UUID.randomUUID().toString() : null)
                    .claim("htm", method)
                    .claim("htu", targetUri)
                    .claim("ath", accessTokenHash(hashedAccessToken != null ? hashedAccessToken : accessToken))
                    .issueTime(Date.from(issuedAt != null ? issuedAt : Instant.now()))
                    .build();
        }
    }

    private static JWSSigner signer(JWK key) throws JOSEException {
        if (key instanceof ECKey ecKey) {
            return new ECDSASigner(ecKey);
        }
        if (key instanceof RSAKey rsaKey) {
            return new RSASSASigner(rsaKey);
        }
        throw new IllegalArgumentException("Unsupported DPoP key type " + key.getKeyType());
    }

    private static String accessTokenHash(String accessToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(accessToken.getBytes(StandardCharsets.US_ASCII));
            return Base64URL.encode(digest).toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
