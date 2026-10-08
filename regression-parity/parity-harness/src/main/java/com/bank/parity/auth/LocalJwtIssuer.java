package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Stand-in for Keycloak in runs without one: serves discovery and JWKS on a local port and mints RS256
 * tokens shaped like the fintechbankx realm (iss, sub, aud, azp, realm_access.roles). Point both the
 * monolith and the services at {@link #issuerUri()} / {@link #jwksUri()}.
 */
public final class LocalJwtIssuer implements TokenProvider, AutoCloseable {

    private final ActorRegistry actors;
    private final RSAKey key;
    private final HttpServer server;
    private final String issuer;

    private LocalJwtIssuer(ActorRegistry actors, RSAKey key, HttpServer server) {
        this.actors = actors;
        this.key = key;
        this.server = server;
        this.issuer = "http://127.0.0.1:" + server.getAddress().getPort() + "/realms/fintechbankx";
    }

    public static LocalJwtIssuer start(ActorRegistry actors) {
        return start(actors, 0);
    }

    public static LocalJwtIssuer start(ActorRegistry actors, int port) {
        try {
            RSAKey key = new RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyID("parity-" + UUID.randomUUID())
                    .algorithm(JWSAlgorithm.RS256).generate();
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            LocalJwtIssuer issuer = new LocalJwtIssuer(actors, key, server);
            String jwks = new JWKSet(key.toPublicJWK()).toString();
            String discovery = "{\"issuer\":\"" + issuer.issuer + "\",\"jwks_uri\":\"" + issuer.jwksUri()
                    + "\",\"id_token_signing_alg_values_supported\":[\"RS256\"],\"subject_types_supported\":[\"public\"],"
                    + "\"response_types_supported\":[\"token\"]}";
            server.createContext("/realms/fintechbankx/protocol/openid-connect/certs", ex -> respond(ex, jwks));
            server.createContext("/realms/fintechbankx/.well-known/openid-configuration", ex -> respond(ex, discovery));
            server.start();
            return issuer;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(200, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }

    public String issuerUri() {
        return issuer;
    }

    public String jwksUri() {
        return issuer + "/protocol/openid-connect/certs";
    }

    @Override
    public Optional<String> tokenFor(String actorName, Map<String, JsonNode> variables, String audience) {
        Actor actor = actors.actor(actorName);
        if (actor.anonymous()) {
            return Optional.empty();
        }
        String subject = actor.subject();
        if (actor.subjectVariable() != null) {
            JsonNode value = variables.get(actor.subjectVariable());
            if (value == null) {
                throw new IllegalArgumentException("actor " + actorName + " needs variable " + actor.subjectVariable());
            }
            subject = value.asText();
        }
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(subject)
                .audience(List.of(audience, "account"))
                .claim("azp", actor.clientId())
                .claim("preferred_username", subject)
                .claim("realm_access", Map.of("roles", actor.roles()))
                .claim("scope", "openid profile")
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now.minusSeconds(5)))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .jwtID(UUID.randomUUID().toString())
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID())
                    .type(JOSEObjectType.JWT).build(), claims);
            jwt.sign(new RSASSASigner(key));
            return Optional.of(jwt.serialize());
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
