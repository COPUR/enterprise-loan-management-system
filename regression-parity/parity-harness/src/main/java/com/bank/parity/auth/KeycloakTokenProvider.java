package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.JWTParser;
import com.nimbusds.jwt.SignedJWT;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Tokens from the real Keycloak realm, with the names the ephemeral-env workflow writes to FBX_ENV_FILE
 * (cicd-templates compose/README, "Regression parity support").
 * <ul>
 *   <li>Service actors (realm role {@code service}) use {@code client_credentials} with their own client and
 *       {@code PARITY_SECRET_<CLIENT_ID>}.</li>
 *   <li>User actors use the {@code password} grant through the {@code parity-suite} client
 *       ({@code PARITY_SECRET_PARITY_SUITE}) as realm user {@code PARITY_USERNAME_<ACTOR>} (default: the actor name)
 *       with {@code PARITY_PASSWORD_<ACTOR>}; without a password the actor has no realm user and is not runnable.</li>
 *   <li>Actors with a {@link KeycloakBinding} private key (open-finance TPPs) use {@code client_credentials} as the
 *       client named by {@code clientIdEnv}, authenticated with {@code private_key_jwt}: an assertion signed with the
 *       private JWK from {@code clientKeyEnv} or {@code clientKeyFile} (PS256 for RSA, ES256 for EC, unless the JWK
 *       names its {@code alg}; {@code kid} header; iss = sub = client id, aud = the issuer, fresh jti, exp 60 s).</li>
 *   <li>Actors whose subject is a scenario variable need {@code linkCustomerId}: before each new subject the realm
 *       user's attribute {@code customer_id} is set to it through the admin API, as {@code parity-suite} (the same
 *       GET and PUT the customer service's identity link makes). Without it they are not runnable.</li>
 * </ul>
 * DPoP actors send a proof (their {@link DpopKeys} key, no {@code ath}) with the token request; a {@code 400
 * use_dpop_nonce} is answered once with a new proof carrying the {@code DPoP-Nonce} (and a new assertion), and the
 * newest nonce goes into later proofs. A {@code Bearer} answer to a DPoP actor makes it not runnable.
 * <p>
 * The token must name the caller the scenarios assume, or the run would compare the wrong caller: customer actors
 * need {@code customer_id} = their subject; private_key_jwt actors need {@code azp} = their {@code clientId} (the TPP
 * the services read) and, unless they are customers, no {@code customer_id}. A mismatch makes the actor not
 * runnable. Tokens are cached per actor (and per subject for scenario subjects); audiences come from the realm.
 */
public final class KeycloakTokenProvider implements TokenProvider {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final String USER_CLIENT_ID = "parity-suite";
    static final String ASSERTION_TYPE = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";
    private static final String TOKEN_SUFFIX = "/protocol/openid-connect/token";
    private static final long ASSERTION_SECONDS = 60;

    private final String tokenEndpoint;
    private final ActorRegistry actors;
    private final Function<String, String> env;
    private final HttpClient client = HttpClient.newHttpClient();
    private final Map<String, AccessToken> cache = new ConcurrentHashMap<>();
    private final DpopKeys dpopKeys = new DpopKeys();
    private final Object linkLock = new Object();
    private volatile String dpopNonce;

    public KeycloakTokenProvider(String tokenEndpoint, ActorRegistry actors, Function<String, String> env) {
        this.tokenEndpoint = tokenEndpoint;
        this.actors = actors;
        this.env = env;
    }

    @Override
    public Optional<String> tokenFor(String actorName, Map<String, JsonNode> variables, String audience) {
        return accessTokenFor(actorName, variables, audience).map(AccessToken::value);
    }

    @Override
    public Optional<AccessToken> accessTokenFor(String actorName, Map<String, JsonNode> variables, String audience) {
        Actor actor = actors.actor(actorName);
        if (actor.anonymous()) {
            return Optional.empty();
        }
        KeycloakBinding binding = actor.keycloak();
        if (binding != null && binding.privateKeyJwt()) {
            return Optional.of(cache.computeIfAbsent(actorName,
                    n -> checked(actor, actor.subject(), fetchAsClient(actor, binding))));
        }
        boolean service = actor.roles().contains("service");
        String password = env.apply("PARITY_PASSWORD_" + envKey(actor.name()));
        if (actor.subjectVariable() != null) {
            if (binding == null || !binding.linkCustomerId()) {
                throw new UnsupportedActorException("actor " + actorName + " needs a per-scenario subject"
                        + " (keycloak.linkCustomerId links it to a realm user)");
            }
            JsonNode value = variables.get(actor.subjectVariable());
            if (value == null) {
                throw new IllegalArgumentException("actor " + actorName + " needs variable " + actor.subjectVariable());
            }
            String subject = value.asText();
            requirePassword(actor, password);
            // one realm user serves every subject in turn: link, then take its token, with nobody in between
            synchronized (linkLock) {
                return Optional.of(cache.computeIfAbsent(actorName + "\u0000" + subject, k -> {
                    linkCustomerId(username(actor), subject);
                    return checked(actor, subject, fetch(actor, false, password));
                }));
            }
        }
        if (!service) {
            requirePassword(actor, password);
        }
        return Optional.of(cache.computeIfAbsent(actorName,
                n -> checked(actor, actor.subject(), fetch(actor, service, password))));
    }

    private static void requirePassword(Actor actor, String password) {
        if (password == null) {
            throw new UnsupportedActorException("actor " + actor.name() + " has no realm user (PARITY_PASSWORD_"
                    + envKey(actor.name()) + " not set)");
        }
    }

    private String username(Actor actor) {
        String username = env.apply("PARITY_USERNAME_" + envKey(actor.name()));
        return username != null ? username : actor.name();
    }

    private AccessToken fetch(Actor actor, boolean service, String password) {
        String clientId = service ? actor.clientId() : USER_CLIENT_ID;
        String secret = env.apply("PARITY_SECRET_" + envKey(clientId));
        return requestToken(actor, () -> {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("client_id", clientId);
            if (secret != null) {
                form.put("client_secret", secret);
            }
            if (service) {
                form.put("grant_type", "client_credentials");
            } else {
                form.put("grant_type", "password");
                form.put("username", username(actor));
                form.put("password", password);
            }
            scope(actor).ifPresent(s -> form.put("scope", s));
            return form;
        });
    }

    private AccessToken fetchAsClient(Actor actor, KeycloakBinding binding) {
        String clientId = env.apply(binding.clientIdEnv());
        if (clientId == null || clientId.isBlank()) {
            throw new UnsupportedActorException("actor " + actor.name() + " has no realm client ("
                    + binding.clientIdEnv() + " not set)");
        }
        JWK key = clientKey(actor, binding);
        return requestToken(actor, () -> {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "client_credentials");
            form.put("client_id", clientId);
            form.put("client_assertion_type", ASSERTION_TYPE);
            form.put("client_assertion", clientAssertion(key, clientId, issuer()));
            scope(actor).ifPresent(s -> form.put("scope", s));
            return form;
        });
    }

    private static Optional<String> scope(Actor actor) {
        StringJoiner scope = new StringJoiner(" ");
        actor.scopes().forEach(scope::add);
        if (actor.keycloak() != null) {
            actor.keycloak().scopes().forEach(scope::add);
        }
        return scope.length() == 0 ? Optional.empty() : Optional.of("openid profile " + scope);
    }

    /** One token request: a fresh form (new assertion) and proof per attempt, one retry on use_dpop_nonce. */
    private AccessToken requestToken(Actor actor, Supplier<Map<String, String>> form) {
        ECKey key = actor.dpop() ? dpopKeys.keyFor(actor.name()) : null;
        HttpResponse<String> response = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(tokenEndpoint))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(encode(form.get())));
            if (key != null) {
                builder.header("DPoP", DpopProof.create(key, "POST", tokenEndpoint, null, dpopNonce));
            }
            response = send(builder.build());
            Optional<String> nonce = response.headers().firstValue("DPoP-Nonce");
            nonce.ifPresent(n -> dpopNonce = n);
            boolean askedForNonce = response.statusCode() == 400 && nonce.isPresent()
                    && "use_dpop_nonce".equals(error(response.body()));
            if (key == null || !askedForNonce) {
                break;
            }
        }
        if (response.statusCode() != 200) {
            throw new TokenUnavailableException("token request for actor " + actor.name() + " failed: "
                    + response.statusCode() + " " + response.body());
        }
        JsonNode json = readJson(response.body());
        if (json == null || !json.hasNonNull("access_token")) {
            throw new TokenUnavailableException("token response for actor " + actor.name() + " has no access_token");
        }
        String token = json.get("access_token").asText();
        if (key == null) {
            return AccessToken.bearer(token);
        }
        String type = json.path("token_type").asText("");
        if (!"DPoP".equalsIgnoreCase(type)) {
            throw new UnsupportedActorException("actor " + actor.name() + " needs a DPoP-bound token but the realm"
                    + " issued token_type '" + type + "' (enable DPoP binding for the client)");
        }
        return new AccessToken(token, key);
    }

    /** The token names the caller the scenarios assume, or the actor cannot be played against this realm. */
    private static AccessToken checked(Actor actor, String subject, AccessToken token) {
        boolean customer = actor.roles().contains("customer");
        boolean client = actor.keycloak() != null && actor.keycloak().privateKeyJwt();
        if (!customer && !client) {
            return token;
        }
        JWTClaimsSet claims;
        try {
            claims = JWTParser.parse(token.value()).getJWTClaimsSet();
        } catch (ParseException e) {
            throw new UnsupportedActorException("actor " + actor.name() + ": the realm token is not a JWT, so its"
                    + " customer_id and azp cannot be checked");
        }
        Object azp = claims.getClaim("azp");
        if (client && !actor.clientId().equals(azp)) {
            throw new UnsupportedActorException("actor " + actor.name() + " needs azp " + actor.clientId()
                    + " (the TPP the services read from the token) but the realm issued azp " + azp);
        }
        Object customerId = claims.getClaim("customer_id");
        if (customer && !java.util.Objects.equals(subject, customerId)) {
            throw new UnsupportedActorException("actor " + actor.name() + " needs customer_id " + subject
                    + " but the realm token carries customer_id " + customerId);
        }
        if (!customer && customerId != null) {
            throw new UnsupportedActorException("actor " + actor.name() + " acts for no customer but the realm token"
                    + " carries customer_id " + customerId);
        }
        for (Map.Entry<String, String> expected : actor.claims().entrySet()) {
            Object actual = claims.getClaim(expected.getKey());
            if (!expected.getValue().equals(actual)) {
                throw new UnsupportedActorException("actor " + actor.name() + " needs " + expected.getKey() + " "
                        + expected.getValue() + " but the realm token carries " + expected.getKey() + " " + actual);
            }
        }
        return token;
    }

    private JWK clientKey(Actor actor, KeycloakBinding binding) {
        String source = binding.clientKeyEnv() != null ? binding.clientKeyEnv() : binding.clientKeyFile();
        String json;
        if (binding.clientKeyEnv() != null) {
            json = env.apply(binding.clientKeyEnv());
            if (json == null || json.isBlank()) {
                throw new UnsupportedActorException("actor " + actor.name() + " has no client key (" + source + " not set)");
            }
        } else {
            try {
                json = Files.readString(Path.of(binding.clientKeyFile()));
            } catch (IOException e) {
                throw new UnsupportedActorException("actor " + actor.name() + " has no client key (cannot read " + source + ")");
            }
        }
        JWK key;
        try {
            key = JWK.parse(json.trim());
        } catch (ParseException e) {
            // never echo the content: it is meant to be a private key
            throw new UnsupportedActorException("actor " + actor.name() + ": " + source + " is not a JWK");
        }
        if (!key.isPrivate() || !(key instanceof RSAKey || key instanceof ECKey)) {
            throw new UnsupportedActorException("actor " + actor.name() + ": " + source + " must hold a private RSA or EC"
                    + " JWK for private_key_jwt");
        }
        return key;
    }

    static String clientAssertion(JWK key, String clientId, String audience) {
        try {
            JWSAlgorithm alg;
            JWSSigner signer;
            if (key instanceof RSAKey rsa) {
                alg = key.getAlgorithm() != null ? JWSAlgorithm.parse(key.getAlgorithm().getName()) : JWSAlgorithm.PS256;
                signer = new RSASSASigner(rsa);
            } else {
                alg = key.getAlgorithm() != null ? JWSAlgorithm.parse(key.getAlgorithm().getName()) : JWSAlgorithm.ES256;
                signer = new ECDSASigner((ECKey) key);
            }
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(clientId).subject(clientId).audience(audience)
                    .jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(ASSERTION_SECONDS))).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(alg).keyID(key.getKeyID()).build(), claims);
            jwt.sign(signer);
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new UnsupportedActorException("client " + clientId + ": cannot sign the client assertion ("
                    + e.getClass().getSimpleName() + ")");
        }
    }

    /** The realm's issuer, which Keycloak (FAPI 2.0) wants as the client assertion audience. */
    String issuer() {
        return tokenEndpoint.endsWith(TOKEN_SUFFIX)
                ? tokenEndpoint.substring(0, tokenEndpoint.length() - TOKEN_SUFFIX.length()) : tokenEndpoint;
    }

    // --- customer_id link (admin API, as parity-suite) ------------------------------------------------------

    private void linkCustomerId(String username, String customerId) {
        String issuer = issuer();
        int realms = issuer.indexOf("/realms/");
        if (realms < 0) {
            throw new UnsupportedActorException("cannot derive the admin API from token endpoint " + tokenEndpoint);
        }
        String users = issuer.substring(0, realms) + "/admin" + issuer.substring(realms) + "/users";
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "client_credentials");
        form.put("client_id", USER_CLIENT_ID);
        String secret = env.apply("PARITY_SECRET_" + envKey(USER_CLIENT_ID));
        if (secret != null) {
            form.put("client_secret", secret);
        }
        HttpResponse<String> tokenResponse = send(HttpRequest.newBuilder(URI.create(tokenEndpoint))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encode(form))).build());
        JsonNode token = readJson(tokenResponse.body());
        if (tokenResponse.statusCode() != 200 || token == null || !token.hasNonNull("access_token")) {
            throw new TokenUnavailableException("admin token for " + USER_CLIENT_ID + " failed: "
                    + tokenResponse.statusCode() + " " + tokenResponse.body());
        }
        String bearer = "Bearer " + token.get("access_token").asText();
        String what = "realm user " + username;

        JsonNode found = readJson(admin(what, HttpRequest.newBuilder(URI.create(users + "?exact=true&username="
                + URLEncoder.encode(username, StandardCharsets.UTF_8))).header("Authorization", bearer).GET()).body());
        String id = null;
        if (found != null) {
            for (JsonNode user : found) {
                if (username.equals(user.path("username").asText())) {
                    id = user.path("id").asText();
                }
            }
        }
        if (id == null) {
            throw new UnsupportedActorException(what + " does not exist in the realm (needed to link customer_id "
                    + customerId + ")");
        }
        String userUrl = users + "/" + URLEncoder.encode(id, StandardCharsets.UTF_8);
        JsonNode user = readJson(admin(what, HttpRequest.newBuilder(URI.create(userUrl))
                .header("Authorization", bearer).GET()).body());
        if (!(user instanceof ObjectNode representation)) {
            throw new TokenUnavailableException(what + ": unreadable admin representation");
        }
        // the whole representation goes back: a PUT with attributes replaces all of them
        representation.withObjectProperty("attributes").putArray("customer_id").add(customerId);
        admin(what, HttpRequest.newBuilder(URI.create(userUrl)).header("Authorization", bearer)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(representation.toString())));
    }

    private HttpResponse<String> admin(String what, HttpRequest.Builder request) {
        HttpResponse<String> response = send(request.build());
        int status = response.statusCode();
        if (status == 401 || status == 403) {
            throw new UnsupportedActorException(USER_CLIENT_ID + " may not manage " + what + " (" + status
                    + "; it needs view-members and manage-members on /customers)");
        }
        if (status / 100 != 2) {
            throw new TokenUnavailableException("admin API for " + what + " failed: " + status + " " + response.body());
        }
        return response;
    }

    // --- plumbing ---------------------------------------------------------------------------------------------

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new TokenUnavailableException("token endpoint unreachable: " + request.uri() + " ("
                    + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TokenUnavailableException("interrupted", e);
        }
    }

    private static String encode(Map<String, String> form) {
        StringJoiner body = new StringJoiner("&");
        form.forEach((k, v) -> body.add(URLEncoder.encode(k, StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(v, StandardCharsets.UTF_8)));
        return body.toString();
    }

    private static JsonNode readJson(String body) {
        try {
            return body == null || body.isBlank() ? null : MAPPER.readTree(body);
        } catch (IOException e) {
            return null;
        }
    }

    private static String error(String body) {
        JsonNode json = readJson(body);
        return json == null ? null : json.path("error").asText(null);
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
