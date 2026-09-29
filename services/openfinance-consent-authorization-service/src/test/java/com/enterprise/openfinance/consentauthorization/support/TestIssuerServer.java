package com.enterprise.openfinance.consentauthorization.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executors;

/**
 * In-JVM OpenID Provider stand-in for the Keycloak FAPI realm. It serves discovery metadata and a JWK set
 * so tests exercise Spring Boot's real issuer-uri JwtDecoder, including issuer, audience and algorithm rules.
 * The signing key is generated at runtime; no key material is committed. The published JWK carries no
 * {@code alg} member, so only the service's configured jws-algorithms restrict which algorithms are accepted.
 */
public final class TestIssuerServer {

    private static TestIssuerServer shared;

    private final HttpServer server;
    private final RSAKey signingKey;
    private final String issuer;

    private TestIssuerServer() {
        try {
            this.signingKey = new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
            this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (JOSEException exception) {
            throw new IllegalStateException("Unable to generate the test issuer key", exception);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        this.issuer = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort()
                + "/realms/fapi-test";
        String jwks = new JWKSet(signingKey.toPublicJWK()).toString();
        String metadata = """
                {"issuer":"%s","jwks_uri":"%s/protocol/openid-connect/certs",\
                "id_token_signing_alg_values_supported":["PS256","ES256"],"subject_types_supported":["public"]}"""
                .formatted(issuer, issuer);
        server.createContext("/realms/fapi-test/.well-known/openid-configuration",
                exchange -> respond(exchange, metadata));
        server.createContext("/realms/fapi-test/protocol/openid-connect/certs",
                exchange -> respond(exchange, jwks));
        server.setExecutor(Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "test-issuer-server");
            thread.setDaemon(true);
            return thread;
        }));
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0)));
    }

    /**
     * One issuer per JVM: Spring caches test contexts, so the issuer must outlive any single test class.
     */
    public static synchronized TestIssuerServer shared() {
        if (shared == null) {
            shared = new TestIssuerServer();
        }
        return shared;
    }

    public String issuer() {
        return issuer;
    }

    RSAKey signingKey() {
        return signingKey;
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
