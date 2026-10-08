package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Tokens from the real Keycloak realm, with the names the ephemeral-env workflow writes to FBX_ENV_FILE.
 * Service actors (realm role {@code service}) use {@code client_credentials} with their own client and
 * {@code PARITY_SECRET_<CLIENT_ID>}. User actors use the {@code password} grant through the
 * {@code parity-suite} client ({@code PARITY_SECRET_PARITY_SUITE}) as realm user
 * {@code PARITY_USERNAME_<ACTOR>} (default: the actor name) with {@code PARITY_PASSWORD_<ACTOR>}; a user
 * actor without a password has no realm user and is not runnable. Tokens are cached per actor; audiences
 * come from the realm's Audience mappers. Actors whose subject must be a scenario variable cannot be served
 * by a fixed realm either.
 */
public final class KeycloakTokenProvider implements TokenProvider {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final String USER_CLIENT_ID = "parity-suite";

    private final String tokenEndpoint;
    private final ActorRegistry actors;
    private final Function<String, String> env;
    private final HttpClient client = HttpClient.newHttpClient();
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public KeycloakTokenProvider(String tokenEndpoint, ActorRegistry actors, Function<String, String> env) {
        this.tokenEndpoint = tokenEndpoint;
        this.actors = actors;
        this.env = env;
    }

    @Override
    public Optional<String> tokenFor(String actorName, Map<String, JsonNode> variables, String audience) {
        Actor actor = actors.actor(actorName);
        if (actor.anonymous()) {
            return Optional.empty();
        }
        if (actor.subjectVariable() != null) {
            throw new UnsupportedActorException("actor " + actorName + " needs a per-scenario subject");
        }
        boolean service = actor.roles().contains("service");
        String password = env.apply("PARITY_PASSWORD_" + envKey(actor.name()));
        if (!service && password == null) {
            throw new UnsupportedActorException("actor " + actorName + " has no realm user (PARITY_PASSWORD_"
                    + envKey(actor.name()) + " not set)");
        }
        return Optional.of(cache.computeIfAbsent(actorName, n -> fetch(actor, service, password)));
    }

    private String fetch(Actor actor, boolean service, String password) {
        Map<String, String> form = new LinkedHashMap<>();
        String clientId = service ? actor.clientId() : USER_CLIENT_ID;
        String secret = env.apply("PARITY_SECRET_" + envKey(clientId));
        form.put("client_id", clientId);
        if (secret != null) {
            form.put("client_secret", secret);
        }
        if (service) {
            form.put("grant_type", "client_credentials");
        } else {
            String username = env.apply("PARITY_USERNAME_" + envKey(actor.name()));
            form.put("grant_type", "password");
            form.put("username", username != null ? username : actor.name());
            form.put("password", password);
        }
        StringJoiner body = new StringJoiner("&");
        form.forEach((k, v) -> body.add(URLEncoder.encode(k, StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(v, StandardCharsets.UTF_8)));
        HttpRequest request = HttpRequest.newBuilder(URI.create(tokenEndpoint))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("token request for actor " + actor.name() + " failed: "
                        + response.statusCode() + " " + response.body());
            }
            return MAPPER.readTree(response.body()).get("access_token").asText();
        } catch (IOException e) {
            throw new IllegalStateException("token endpoint unreachable: " + tokenEndpoint, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }

    static String envKey(String name) {
        return name == null ? "" : name.toUpperCase().replaceAll("[^A-Z0-9]", "_");
    }

    /** The actor cannot be represented with this provider. */
    public static final class UnsupportedActorException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public UnsupportedActorException(String message) {
            super(message);
        }
    }
}
