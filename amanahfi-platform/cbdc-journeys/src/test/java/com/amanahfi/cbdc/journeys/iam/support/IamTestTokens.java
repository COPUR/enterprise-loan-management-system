package com.amanahfi.cbdc.journeys.iam.support;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Test-only token factory that mimics a Keycloak realm: PS256-signed, DPoP-bound access
 * tokens carrying realm_access / resource_access roles and an acr claim, plus a local JWKS endpoint.
 * Keys are generated in memory per test run and never written to disk.
 */
public final class IamTestTokens implements AutoCloseable {

    public static final String AUDIENCE = "cbdc-wallet-api";

    private final RSAKey realmKey;
    private final RSAKey rogueKey;
    private final ECKey dpopKey;
    private final HttpServer jwksServer;
    private final String issuer;

    public IamTestTokens(String issuer) {
        try {
            this.issuer = issuer;
            this.realmKey = new RSAKeyGenerator(2048).keyID("cbdc-realm-ps256-" + UUID.randomUUID()).generate();
            this.rogueKey = new RSAKeyGenerator(2048).keyID(realmKey.getKeyID()).generate();
            this.dpopKey = new ECKeyGenerator(Curve.P_256).generate();
            this.jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] body = new JWKSet(realmKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            jwksServer.createContext("/certs", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            jwksServer.start();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    public String jwksUri() {
        return "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/certs";
    }

    public String issuer() {
        return issuer;
    }

    public TokenBuilder token(String sub) {
        return new TokenBuilder(sub);
    }

    public ECKey dpopKey() {
        return dpopKey;
    }

    public String dpopProof(String method, String htu, String accessToken) {
        try {
            String ath = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(accessToken.getBytes(StandardCharsets.US_ASCII)));
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .jwtID(UUID.randomUUID().toString())
                    .claim("htm", method)
                    .claim("htu", htu)
                    .claim("ath", ath)
                    .issueTime(new Date())
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
                    .type(new JOSEObjectType("dpop+jwt")).jwk(dpopKey.toPublicJWK()).build(), claims);
            jwt.sign(new ECDSASigner(dpopKey));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    public void close() {
        jwksServer.stop(0);
    }

    public final class TokenBuilder {
        private final String sub;
        private List<String> realmRoles = List.of();
        private List<String> clientRoles = List.of();
        private String acr = "loa1";
        private String aud = AUDIENCE;
        private String iss = issuer;
        private String scope = "cbdc:wallet.read cbdc:wallet.transfer cbdc:journey.read";
        private JWSAlgorithm alg = JWSAlgorithm.PS256;
        private boolean rogue;
        private Instant exp = Instant.now().plusSeconds(300);

        private TokenBuilder(String sub) {
            this.sub = sub;
        }

        public TokenBuilder realmRoles(String... roles) { this.realmRoles = List.of(roles); return this; }
        public TokenBuilder clientRoles(String... roles) { this.clientRoles = List.of(roles); return this; }
        public TokenBuilder acr(String value) { this.acr = value; return this; }
        public TokenBuilder audience(String value) { this.aud = value; return this; }
        public TokenBuilder issuer(String value) { this.iss = value; return this; }
        public TokenBuilder scope(String value) { this.scope = value; return this; }
        public TokenBuilder alg(JWSAlgorithm value) { this.alg = value; return this; }
        public TokenBuilder signedByRogueKey() { this.rogue = true; return this; }
        public TokenBuilder expiresAt(Instant value) { this.exp = value; return this; }

        public String build() {
            try {
                JWTClaimsSet.Builder c = new JWTClaimsSet.Builder()
                        .subject(sub).issuer(iss).audience(aud)
                        .issueTime(Date.from(Instant.now().minusSeconds(2)))
                        .notBeforeTime(Date.from(Instant.now().minusSeconds(2)))
                        .expirationTime(Date.from(exp))
                        .jwtID(UUID.randomUUID().toString())
                        .claim("scope", scope)
                        .claim("azp", "cbdc-wallet-app")
                        .claim("realm_access", Map.of("roles", realmRoles))
                        .claim("resource_access", Map.of(AUDIENCE, Map.of("roles", clientRoles)))
                        .claim("cnf", Map.of("jkt", dpopKey.computeThumbprint().toString()));
                if (acr != null) {
                    c.claim("acr", acr);
                }
                RSAKey signer = rogue ? rogueKey : realmKey;
                SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(alg).keyID(signer.getKeyID()).type(JOSEObjectType.JWT).build(), c.build());
                jwt.sign(new RSASSASigner(signer));
                return jwt.serialize();
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }
    }
}
