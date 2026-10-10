package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.ECKey;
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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Stand-in for Keycloak in runs without one: serves discovery and JWKS on a local port and mints RS256
 * tokens shaped like the fintechbankx realm (iss, sub, aud, azp, realm_access.roles). Point both the
 * monolith and the services at {@link #issuerUri()} / {@link #jwksUri()}. Services that call each other
 * get client-credentials tokens from the token endpoint, with {@code aud} set to every service id of the run
 * (what the realm's audience mappers do). The client secret is not checked.
 */
public final class LocalJwtIssuer implements TokenProvider, AutoCloseable {

    private final ActorRegistry actors;
    private final RSAKey key;
    private final HttpServer server;
    private final String issuer;
    private final List<String> clientAudiences;
    private final DpopKeys dpopKeys = new DpopKeys();

    private LocalJwtIssuer(ActorRegistry actors, RSAKey key, HttpServer server, List<String> clientAudiences) {
        this.actors = actors;
        this.key = key;
        this.server = server;
        this.clientAudiences = List.copyOf(clientAudiences);
        this.issuer = "http://127.0.0.1:" + server.getAddress().getPort() + "/realms/fintechbankx";
    }

    public static LocalJwtIssuer start(ActorRegistry actors) {
        return start(actors, 0);
    }

    public static LocalJwtIssuer start(ActorRegistry actors, int port) {
        return start(actors, port, null, List.of());
    }

    /**
     * @param keyFile         where the signing key is kept between runs, so services that cached the JWKS keep
     *                        accepting tokens; {@code null} generates a fresh key
     * @param clientAudiences audiences of client-credentials tokens from the token endpoint
     */
    public static LocalJwtIssuer start(ActorRegistry actors, int port, Path keyFile, List<String> clientAudiences) {
        try {
            RSAKey key = loadOrGenerate(keyFile);
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            LocalJwtIssuer issuer = new LocalJwtIssuer(actors, key, server, clientAudiences);
            String jwks = new JWKSet(key.toPublicJWK()).toString();
            String discovery = "{\"issuer\":\"" + issuer.issuer + "\",\"jwks_uri\":\"" + issuer.jwksUri()
                    + "\",\"id_token_signing_alg_values_supported\":[\"RS256\"],\"subject_types_supported\":[\"public\"],"
                    + "\"response_types_supported\":[\"token\"]}";
            server.createContext("/realms/fintechbankx/protocol/openid-connect/certs", ex -> respond(ex, jwks));
            server.createContext("/realms/fintechbankx/.well-known/openid-configuration", ex -> respond(ex, discovery));
            server.createContext("/realms/fintechbankx/protocol/openid-connect/token", issuer::token);
            server.start();
            return issuer;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey loadOrGenerate(Path keyFile) throws IOException, JOSEException {
        if (keyFile != null && Files.exists(keyFile)) {
            try {
                return RSAKey.parse(Files.readString(keyFile));
            } catch (ParseException e) {
                throw new IllegalStateException("unreadable issuer key " + keyFile, e);
            }
        }
        RSAKey key = new RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).keyID("parity-" + UUID.randomUUID())
                .algorithm(JWSAlgorithm.RS256).generate();
        if (keyFile != null) {
            if (keyFile.toAbsolutePath().getParent() != null) {
                Files.createDirectories(keyFile.toAbsolutePath().getParent());
            }
            Files.writeString(keyFile, key.toJSONString());
        }
        return key;
    }

    private void token(com.sun.net.httpserver.HttpExchange ex) throws IOException {
        Map<String, String> form = new HashMap<>();
        for (String pair : new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                form.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        String clientId = form.get("client_id");
        String authorization = ex.getRequestHeaders().getFirst("Authorization");
        if (authorization != null && authorization.startsWith("Basic ")) {
            String decoded = new String(Base64.getDecoder().decode(authorization.substring(6)), StandardCharsets.UTF_8);
            clientId = URLDecoder.decode(decoded.substring(0, Math.max(decoded.indexOf(':'), 0)), StandardCharsets.UTF_8);
        }
        if (!"POST".equals(ex.getRequestMethod()) || !"client_credentials".equals(form.get("grant_type"))
                || clientId == null || clientId.isBlank()) {
            respond(ex, 400, "{\"error\":\"unsupported_grant_type\"}");
            return;
        }
        String client = clientId;
        Actor actor = actors.all().values().stream().filter(a -> client.equals(a.clientId()) && a.subjectVariable() == null)
                .filter(a -> a.roles().contains("service")).findFirst().orElse(null);
        String subject = actor != null && actor.subject() != null ? actor.subject() : "service-account-" + client;
        List<String> audience = new ArrayList<>(clientAudiences);
        audience.add("account");
        String token = sign(subject, audience, client, List.of("service"), List.of(), null);
        respond(ex, 200, "{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":900}");
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, String body) throws IOException {
        respond(ex, 200, body);
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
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
        return accessTokenFor(actorName, variables, audience).map(AccessToken::value);
    }

    /** DPoP actors get {@code cnf.jkt} naming their stable proof key, which comes back with the token. */
    @Override
    public Optional<AccessToken> accessTokenFor(String actorName, Map<String, JsonNode> variables, String audience) {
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
        ECKey dpopKey = actor.dpop() ? dpopKeys.keyFor(actor.name()) : null;
        return Optional.of(new AccessToken(sign(subject, List.of(audience, "account"), actor.clientId(), actor.roles(),
                actor.scopes(), dpopKey, actor.claims()), dpopKey));
    }

    private String sign(String subject, List<String> audience, String clientId, List<String> roles,
                        List<String> scopes, ECKey dpopKey) {
        return sign(subject, audience, clientId, roles, scopes, dpopKey, Map.of());
    }

    private String sign(String subject, List<String> audience, String clientId, List<String> roles,
                        List<String> scopes, ECKey dpopKey, Map<String, String> extraClaims) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder();
        extraClaims.forEach(builder::claim);
        if (roles.contains("customer")) {
            // the platform contract names the end user by customer_id (Keycloak's sub is a UUID)
            builder.claim("customer_id", subject);
        }
        if (dpopKey != null) {
            builder.claim("cnf", Map.of("jkt", DpopKeys.thumbprint(dpopKey)));
        }
        String scope = scopes.isEmpty() ? "openid profile" : "openid profile " + String.join(" ", scopes);
        JWTClaimsSet claims = builder
                .issuer(issuer)
                .subject(subject)
                .audience(audience)
                .claim("azp", clientId)
                .claim("preferred_username", subject)
                .claim("realm_access", Map.of("roles", roles))
                .claim("scope", scope)
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now.minusSeconds(5)))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .jwtID(UUID.randomUUID().toString())
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID())
                    .type(JOSEObjectType.JWT).build(), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
