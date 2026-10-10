package com.bank.parity.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.JWTParser;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Env names follow the ephemeral-env FBX_ENV_FILE (cicd-templates PR #11, compose/README "Regression parity
 * support"). The stub realm mints unsigned JWTs with the claims the harness checks ({@code azp},
 * {@code customer_id}) and serves the admin user endpoints the customer service also uses.
 */
class KeycloakTokenProviderTest {

    private static final String TOKEN_PATH = "/realms/fintechbankx/protocol/openid-connect/token";
    private static final String USERS_PATH = "/admin/realms/fintechbankx/users";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer keycloak;
    private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    private String tokenEndpoint;
    private String issuer;
    private final List<String> dpopHeaders = new CopyOnWriteArrayList<>();
    private volatile boolean realmBindsDpop = true;
    /** customer_id per realm username, as the user attribute holds it (admin PUTs change it). */
    private final Map<String, String> realmUsers = new ConcurrentHashMap<>();
    /** the azp the realm puts on tokens of a client, when it differs from client_id (a misnamed client) */
    private final Map<String, String> azpOverride = new ConcurrentHashMap<>();
    /** extra claims the fake realm adds per client (stands in for a default client scope such as fbx_client_type) */
    private final Map<String, Map<String, String>> realmClaims = new java.util.HashMap<>();
    /** non-null: proofs must carry this nonce, else use_dpop_nonce; rotating: every answer asks for a new one */
    private final AtomicReference<String> requiredNonce = new AtomicReference<>();
    private volatile boolean rotateNonce;
    private volatile boolean adminForbidden;
    private final List<String> adminCalls = new CopyOnWriteArrayList<>();
    private final List<JsonNode> userPuts = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        keycloak = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        keycloak.createContext(TOKEN_PATH, this::token);
        keycloak.createContext(USERS_PATH, this::users);
        keycloak.start();
        issuer = "http://127.0.0.1:" + keycloak.getAddress().getPort() + "/realms/fintechbankx";
        tokenEndpoint = issuer + "/protocol/openid-connect/token";
        realmUsers.put("parity-customer", "CUST-12345678");
        realmUsers.put("tpp", "PSU-001");
    }

    @AfterEach
    void stop() {
        keycloak.stop(0);
    }

    private void token(HttpExchange ex) throws IOException {
        Map<String, String> form = form(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        requests.add(form);
        String proof = ex.getRequestHeaders().getFirst("DPoP");
        dpopHeaders.add(proof == null ? "" : proof);
        String nonce = requiredNonce.get();
        if (proof != null && nonce != null && !nonce.equals(claim(proof, "nonce"))) {
            ex.getResponseHeaders().add("DPoP-Nonce", nonce);
            if (rotateNonce) {
                requiredNonce.set(nonce + "x");
            }
            respond(ex, 400, "{\"error\":\"use_dpop_nonce\",\"error_description\":\"Authorization server requires nonce in DPoP proof\"}");
            return;
        }
        String clientId = form.get("client_id");
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().jwtID("tok-" + requests.size())
                .claim("azp", azpOverride.getOrDefault(clientId, clientId));
        String customerId = switch (form.getOrDefault("grant_type", "")) {
            case "password" -> realmUsers.get(form.get("username"));
            // stands in for an optional client scope with a hardcoded customer_id claim
            case "client_credentials" -> java.util.Arrays.stream(form.getOrDefault("scope", "").split(" "))
                    .filter(s -> s.startsWith("parity-psu-")).map(s -> s.substring("parity-psu-".length()))
                    .findFirst().orElse(null);
            default -> null;
        };
        if (customerId != null) {
            claims.claim("customer_id", customerId);
        }
        realmClaims.getOrDefault(clientId, Map.of()).forEach(claims::claim);
        String type = proof != null && realmBindsDpop ? "DPoP" : "Bearer";
        respond(ex, 200, "{\"access_token\":\"" + new PlainJWT(claims.build()).serialize() + "\",\"token_type\":\"" + type + "\"}");
    }

    private void users(HttpExchange ex) throws IOException {
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        adminCalls.add(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + (auth == null ? "-" : claim(auth.substring(7), "azp")));
        if (adminForbidden || auth == null || !"parity-suite".equals(claim(auth.substring(7), "azp"))) {
            respond(ex, 403, "{\"error\":\"HTTP 403 Forbidden\"}");
            return;
        }
        String path = ex.getRequestURI().getPath();
        if (path.equals(USERS_PATH) && "GET".equals(ex.getRequestMethod())) {
            Map<String, String> query = form(ex.getRequestURI().getRawQuery());
            String username = query.get("username");
            respond(ex, 200, realmUsers.containsKey(username) && "true".equals(query.get("exact"))
                    ? "[{\"id\":\"uid-" + username + "\",\"username\":\"" + username + "\"}]" : "[]");
            return;
        }
        String username = path.substring(USERS_PATH.length() + "/uid-".length());
        if ("GET".equals(ex.getRequestMethod())) {
            ObjectNode user = MAPPER.createObjectNode().put("id", "uid-" + username).put("username", username)
                    .put("email", username + "@parity.invalid");
            ObjectNode attributes = user.putObject("attributes");
            attributes.putArray("locale").add("en");
            attributes.putArray("customer_id").add(realmUsers.get(username));
            respond(ex, 200, user.toString());
        } else if ("PUT".equals(ex.getRequestMethod())) {
            JsonNode user = MAPPER.readTree(ex.getRequestBody());
            userPuts.add(user);
            realmUsers.put(username, user.path("attributes").path("customer_id").path(0).asText());
            ex.sendResponseHeaders(204, -1);
            ex.close();
        }
    }

    private static Map<String, String> form(String raw) {
        Map<String, String> form = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return form;
        }
        for (String pair : raw.split("&")) {
            String[] kv = pair.split("=", 2);
            form.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return form;
    }

    private static String claim(String jwt, String name) {
        try {
            return (String) JWTParser.parse(jwt).getJWTClaimsSet().getClaim(name);
        } catch (java.text.ParseException e) {
            return null;
        }
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }

    private static String jti(String token) {
        try {
            return JWTParser.parse(token).getJWTClaimsSet().getJWTID();
        } catch (java.text.ParseException e) {
            throw new AssertionError(e);
        }
    }

    private ActorRegistry actors() {
        return new ActorRegistry(Map.of(
                "banker", new Actor("banker", List.of("banker"), "banker-1", null, "fintechbankx-web", false),
                "customer", new Actor("customer", List.of("customer"), "CUST-12345678", null, "fintechbankx-mobile", false),
                "other_customer", new Actor("other_customer", List.of("customer"), "CUST-99999999", null, "fintechbankx-mobile", false),
                "svc_loan", new Actor("svc_loan", List.of("service"), "service-account-svc-ln-loan-lifecycle", null,
                        "svc-ln-loan-lifecycle", false)));
    }

    @Test
    void userActorsUseThePasswordGrantThroughTheParitySuiteClient() {
        Map<String, String> env = Map.of(
                "PARITY_USERNAME_BANKER", "parity-banker",
                "PARITY_PASSWORD_BANKER", "pw",
                "PARITY_SECRET_PARITY_SUITE", "suite-secret");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors(), env::get);

        assertThat(tokens.tokenFor("banker", Map.of(), "svc-ln-loan-lifecycle")).map(KeycloakTokenProviderTest::jti)
                .contains("tok-1");
        assertThat(requests.getFirst()).containsEntry("grant_type", "password")
                .containsEntry("client_id", "parity-suite")
                .containsEntry("client_secret", "suite-secret")
                .containsEntry("username", "parity-banker")
                .containsEntry("password", "pw");
    }

    @Test
    void serviceActorsUseClientCredentialsWithTheirOwnSecret() {
        Map<String, String> env = Map.of("PARITY_SECRET_SVC_LN_LOAN_LIFECYCLE", "loan-secret");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors(), env::get);

        tokens.tokenFor("svc_loan", Map.of(), "svc-cus-profile-kyc");

        assertThat(requests.getFirst()).containsEntry("grant_type", "client_credentials")
                .containsEntry("client_id", "svc-ln-loan-lifecycle")
                .containsEntry("client_secret", "loan-secret");
    }

    @Test
    void userActorsWithoutARealmUserAreNotRunnable() {
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors(), Map.<String, String>of()::get);

        assertThatThrownBy(() -> tokens.tokenFor("other_customer", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("PARITY_PASSWORD_OTHER_CUSTOMER");
        assertThat(requests).isEmpty();
    }

    @Test
    void aCustomerActorWhoseRealmUserCarriesTheRightCustomerIdGetsItsToken() {
        Map<String, String> env = Map.of("PARITY_USERNAME_CUSTOMER", "parity-customer", "PARITY_PASSWORD_CUSTOMER", "pw");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors(), env::get);

        assertThat(tokens.tokenFor("customer", Map.of(), "svc-cus-profile-kyc")).isPresent();
    }

    @Test
    void aCustomerActorWhoseRealmUserCarriesAnotherCustomerIdIsNotRunnable() {
        // other_customer must be CUST-99999999; a realm user linked to CUST-12345678 would test the owner, not a stranger
        Map<String, String> env = Map.of("PARITY_USERNAME_OTHER_CUSTOMER", "parity-customer",
                "PARITY_PASSWORD_OTHER_CUSTOMER", "pw");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors(), env::get);

        assertThatThrownBy(() -> tokens.tokenFor("other_customer", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("CUST-99999999").hasMessageContaining("CUST-12345678");
    }

    private ActorRegistry tppActors() {
        return new ActorRegistry(Map.of("tpp", new Actor("tpp", List.of("customer"), "PSU-001", null, "TPP-001", false,
                true, List.of("read_accounts"))));
    }

    @Test
    void dpopActorsSendAProofWithTheTokenRequestAndGetABoundToken() throws Exception {
        Map<String, String> env = Map.of("PARITY_PASSWORD_TPP", "pw");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, tppActors(), env::get);

        AccessToken token = tokens.accessTokenFor("tpp", Map.of(), "svc-of-personal-financial-data").orElseThrow();

        assertThat(jti(token.value())).isEqualTo("tok-1");
        assertThat(token.dpopKey()).isNotNull();
        SignedJWT proof = SignedJWT.parse(dpopHeaders.getFirst());
        assertThat(proof.getJWTClaimsSet().getStringClaim("htm")).isEqualTo("POST");
        assertThat(proof.getJWTClaimsSet().getStringClaim("htu")).isEqualTo(tokenEndpoint);
        assertThat(proof.getHeader().getJWK().computeThumbprint()).isEqualTo(token.dpopKey().computeThumbprint());
    }

    @Test
    void aRealmThatDoesNotBindDpopMakesTheActorNotRunnable() {
        realmBindsDpop = false;
        Map<String, String> env = Map.of("PARITY_PASSWORD_TPP", "pw");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, tppActors(), env::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("tpp", Map.of(), "svc-of-personal-financial-data"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("DPoP");
    }

    @Test
    void aRejectedTokenRequestIsATokenFailureWithTheStatus() {
        keycloak.removeContext(TOKEN_PATH);
        keycloak.createContext(TOKEN_PATH, ex -> respond(ex, 401, "{\"error\":\"invalid_client\"}"));
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, tppActors(), Map.of("PARITY_PASSWORD_TPP", "pw")::get);

        assertThatThrownBy(() -> tokens.tokenFor("tpp", Map.of(), "x"))
                .isInstanceOf(TokenUnavailableException.class)
                .hasMessageContaining("401");
    }

    @Test
    void anUnreachableTokenEndpointIsATokenFailure() {
        KeycloakTokenProvider tokens = new KeycloakTokenProvider("http://127.0.0.1:1/token", tppActors(),
                Map.of("PARITY_PASSWORD_TPP", "pw")::get);

        assertThatThrownBy(() -> tokens.tokenFor("tpp", Map.of(), "x"))
                .isInstanceOf(TokenUnavailableException.class)
                .hasMessageContaining("127.0.0.1:1");
    }

    // --- open-finance TPP clients: private_key_jwt + DPoP (compose/README "TPP token") -------------------------

    private static RSAKey tppKey() throws Exception {
        return new RSAKeyGenerator(2048).keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.PS256)
                .keyIDFromThumbprint(true).generate();
    }

    private static Actor tpp(String name, String subject, List<String> roles, String clientId, KeycloakBinding binding) {
        return new Actor(name, roles, subject, null, clientId, false, true, List.of("read_accounts"), binding);
    }

    private static final KeycloakBinding TPP_ENV = new KeycloakBinding("PARITY_TPP_CLIENT_ID", "PARITY_TPP_PRIVATE_JWK",
            null, List.of("parity-psu-PSU-001"), false);

    private ActorRegistry privateKeyJwtActors() {
        return new ActorRegistry(Map.of(
                "of_tpp_psu", tpp("of_tpp_psu", "PSU-001", List.of("customer"), "TPP-001", TPP_ENV),
                "of_tpp_client", tpp("of_tpp_client", "service-account-tpp-001", List.of("tpp"), "TPP-001",
                        new KeycloakBinding("PARITY_TPP_CLIENT_ID", "PARITY_TPP_PRIVATE_JWK", null, List.of(), false))));
    }

    @Test
    void tppActorsAuthenticateWithAPrivateKeyJwtAssertionAndADpopProof() throws Exception {
        RSAKey key = tppKey();
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", key.toJSONString(),
                "PARITY_SECRET_PARITY_SUITE", "suite-secret");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, privateKeyJwtActors(), env::get);

        AccessToken token = tokens.accessTokenFor("of_tpp_psu", Map.of(), "svc-of-consent-authorization").orElseThrow();

        assertThat(token.bound()).isTrue();
        Map<String, String> form = requests.getFirst();
        assertThat(form).containsEntry("grant_type", "client_credentials")
                .containsEntry("client_id", "TPP-001")
                .containsEntry("client_assertion_type", "urn:ietf:params:oauth:client-assertion-type:jwt-bearer")
                .containsEntry("scope", "openid profile read_accounts parity-psu-PSU-001")
                .doesNotContainKey("client_secret").doesNotContainKey("password");
        SignedJWT assertion = SignedJWT.parse(form.get("client_assertion"));
        assertThat(assertion.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.PS256);
        assertThat(assertion.getHeader().getKeyID()).isEqualTo(key.getKeyID());
        assertThat(assertion.verify(new RSASSAVerifier(key.toRSAPublicKey()))).isTrue();
        JWTClaimsSet claims = assertion.getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo("TPP-001");
        assertThat(claims.getSubject()).isEqualTo("TPP-001");
        assertThat(claims.getAudience()).containsExactly(issuer);
        assertThat(claims.getJWTID()).isNotBlank();
        assertThat(claims.getExpirationTime().getTime() - claims.getIssueTime().getTime()).isPositive().isLessThanOrEqualTo(60_000);
        // the proof key is the suite's own, never the client key
        SignedJWT proof = SignedJWT.parse(dpopHeaders.getFirst());
        assertThat(proof.getHeader().getJWK().computeThumbprint()).isEqualTo(token.dpopKey().computeThumbprint())
                .isNotEqualTo(key.computeThumbprint());
    }

    @Test
    void theClientKeyCanComeFromAFileNamedInTheCatalog(@TempDir Path dir) throws Exception {
        RSAKey key = tppKey();
        Path file = dir.resolve("tpp.jwk.json");
        Files.writeString(file, key.toJSONString());
        ActorRegistry actors = new ActorRegistry(Map.of("of_tpp_psu", tpp("of_tpp_psu", "PSU-001", List.of("customer"), "TPP-001",
                new KeycloakBinding("PARITY_TPP_CLIENT_ID", null, file.toString(), List.of("parity-psu-PSU-001"), false))));
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors, Map.of("PARITY_TPP_CLIENT_ID", "TPP-001")::get);

        tokens.accessTokenFor("of_tpp_psu", Map.of(), "svc").orElseThrow();

        assertThat(SignedJWT.parse(requests.getFirst().get("client_assertion")).verify(new RSASSAVerifier(key.toRSAPublicKey()))).isTrue();
    }

    @Test
    void aMissingClientKeyIsNotRunnableAndOnlyTheVariableIsNamed() {
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, privateKeyJwtActors(),
                Map.of("PARITY_TPP_CLIENT_ID", "TPP-001")::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("of_tpp_psu", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("PARITY_TPP_PRIVATE_JWK");
        assertThat(requests).isEmpty();
    }

    @Test
    void aPublicJwkCannotSignTheAssertion() throws Exception {
        RSAKey key = tppKey();
        String publicJwk = key.toPublicJWK().toJSONString();
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, privateKeyJwtActors(),
                Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", publicJwk)::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("of_tpp_psu", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("PARITY_TPP_PRIVATE_JWK").hasMessageContaining("private")
                .hasMessageNotContaining(key.getModulus().toString());
        assertThat(requests).isEmpty();
    }

    @Test
    void useDpopNonceIsAnsweredOnceWithAFreshProofAndAFreshAssertion() throws Exception {
        requiredNonce.set("n-1");
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", tppKey().toJSONString());
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, privateKeyJwtActors(), env::get);

        tokens.accessTokenFor("of_tpp_psu", Map.of(), "svc").orElseThrow();
        tokens.accessTokenFor("of_tpp_client", Map.of(), "svc").orElseThrow();

        // first request without nonce, retry with it, and the next actor starts with the newest nonce
        assertThat(requests).hasSize(3);
        assertThat(SignedJWT.parse(dpopHeaders.get(0)).getJWTClaimsSet().getClaim("nonce")).isNull();
        SignedJWT retry = SignedJWT.parse(dpopHeaders.get(1));
        assertThat(retry.getJWTClaimsSet().getStringClaim("nonce")).isEqualTo("n-1");
        assertThat(retry.getJWTClaimsSet().getJWTID()).isNotEqualTo(SignedJWT.parse(dpopHeaders.get(0)).getJWTClaimsSet().getJWTID());
        assertThat(SignedJWT.parse(requests.get(1).get("client_assertion")).getJWTClaimsSet().getJWTID())
                .isNotEqualTo(SignedJWT.parse(requests.get(0).get("client_assertion")).getJWTClaimsSet().getJWTID());
        assertThat(SignedJWT.parse(dpopHeaders.get(2)).getJWTClaimsSet().getStringClaim("nonce")).isEqualTo("n-1");
    }

    @Test
    void aSecondUseDpopNonceIsATokenFailure() throws Exception {
        requiredNonce.set("n-1");
        rotateNonce = true;
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", tppKey().toJSONString());
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, privateKeyJwtActors(), env::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("of_tpp_psu", Map.of(), "svc"))
                .isInstanceOf(TokenUnavailableException.class)
                .hasMessageContaining("use_dpop_nonce");
        assertThat(requests).hasSize(2);
    }

    @Test
    void aTokenIssuedToAnotherTppIsNotRunnable() throws Exception {
        // the services take the TPP from azp: a parity-tpp token would play the scenario as a different TPP
        azpOverride.put("TPP-001", "parity-tpp");
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", tppKey().toJSONString());
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, privateKeyJwtActors(), env::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("of_tpp_client", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("azp").hasMessageContaining("parity-tpp").hasMessageContaining("TPP-001");
    }

    @Test
    void aTppTokenWithoutThePsuOfTheActorIsNotRunnable() throws Exception {
        ActorRegistry actors = new ActorRegistry(Map.of("of_tpp_psu", tpp("of_tpp_psu", "PSU-001", List.of("customer"), "TPP-001",
                new KeycloakBinding("PARITY_TPP_CLIENT_ID", "PARITY_TPP_PRIVATE_JWK", null, List.of(), false))));
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", tppKey().toJSONString());
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors, env::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("of_tpp_psu", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("customer_id").hasMessageContaining("PSU-001");
    }

    @Test
    void aTppActingForItselfMustNotCarryACustomer() throws Exception {
        ActorRegistry actors = new ActorRegistry(Map.of("of_tpp_client", tpp("of_tpp_client", "service-account-tpp-001",
                List.of("tpp"), "TPP-001", TPP_ENV)));
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", tppKey().toJSONString());
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors, env::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("of_tpp_client", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("customer_id");
    }

    private ActorRegistry typedTppActors() {
        return new ActorRegistry(Map.of("of_tpp_client", new Actor("of_tpp_client", List.of("tpp"), "service-account-tpp-001",
                null, "TPP-001", false, true, List.of("read_accounts"),
                new KeycloakBinding("PARITY_TPP_CLIENT_ID", "PARITY_TPP_PRIVATE_JWK", null, List.of(), false),
                Map.of("fbx_client_type", "open-finance-tpp"))));
    }

    @Test
    void anActorsClaimsMustBeInTheRealmToken() throws Exception {
        realmClaims.put("TPP-001", Map.of("fbx_client_type", "open-finance-tpp"));
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", tppKey().toJSONString());

        assertThat(new KeycloakTokenProvider(tokenEndpoint, typedTppActors(), env::get)
                .accessTokenFor("of_tpp_client", Map.of(), "svc")).isPresent();
    }

    @Test
    void aRealmTokenWithoutTheActorsClaimIsNotRunnable() throws Exception {
        // RtP refuses a TPP token without fbx_client_type=open-finance-tpp: a realm that does not emit it would turn
        // every TPP step into a 403 that says nothing about the service
        realmClaims.put("TPP-001", Map.of("fbx_client_type", "first-party-public"));
        Map<String, String> env = Map.of("PARITY_TPP_CLIENT_ID", "TPP-001", "PARITY_TPP_PRIVATE_JWK", tppKey().toJSONString());
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, typedTppActors(), env::get);

        assertThatThrownBy(() -> tokens.accessTokenFor("of_tpp_client", Map.of(), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("fbx_client_type").hasMessageContaining("open-finance-tpp")
                .hasMessageContaining("first-party-public");
    }

    // --- scenario-created customers: link the realm user's customer_id first ---------------------------------

    private ActorRegistry ownerActors() {
        return new ActorRegistry(Map.of("customer_owner", new Actor("customer_owner", List.of("customer"), null, "customerId",
                "fintechbankx-mobile", false, false, List.of(), new KeycloakBinding(null, null, null, List.of(), true))));
    }

    private static final Map<String, String> OWNER_ENV = Map.of(
            "PARITY_USERNAME_CUSTOMER_OWNER", "parity-customer-owner",
            "PARITY_PASSWORD_CUSTOMER_OWNER", "pw",
            "PARITY_SECRET_PARITY_SUITE", "suite-secret");

    @Test
    void aScenarioSubjectIsLinkedToTheRealmUserBeforeItsToken() {
        realmUsers.put("parity-customer-owner", "CUST-UNLINKED");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, ownerActors(), OWNER_ENV::get);

        String first = tokens.tokenFor("customer_owner", Map.of("customerId", TextNode.valueOf("CUST-AAAA0001")), "svc").orElseThrow();
        String again = tokens.tokenFor("customer_owner", Map.of("customerId", TextNode.valueOf("CUST-AAAA0001")), "svc").orElseThrow();
        String other = tokens.tokenFor("customer_owner", Map.of("customerId", TextNode.valueOf("CUST-BBBB0002")), "svc").orElseThrow();

        assertThat(claim(first, "customer_id")).isEqualTo("CUST-AAAA0001");
        assertThat(again).isEqualTo(first);
        assertThat(claim(other, "customer_id")).isEqualTo("CUST-BBBB0002");
        // admin calls as parity-suite: find the user, read it, write it back with only customer_id changed
        assertThat(adminCalls).hasSize(6).allMatch(c -> c.endsWith(" parity-suite"));
        assertThat(adminCalls.getFirst()).startsWith("GET " + USERS_PATH + "?").contains("username=parity-customer-owner")
                .contains("exact=true");
        assertThat(userPuts).hasSize(2);
        assertThat(userPuts.getFirst().path("attributes").path("customer_id")).hasSize(1);
        assertThat(userPuts.getFirst().path("attributes").path("customer_id").path(0).asText()).isEqualTo("CUST-AAAA0001");
        assertThat(userPuts.getFirst().path("attributes").path("locale").path(0).asText()).isEqualTo("en");
        assertThat(userPuts.getFirst().path("email").asText()).isEqualTo("parity-customer-owner@parity.invalid");
        assertThat(requests.stream().filter(r -> "password".equals(r.get("grant_type"))))
                .allMatch(r -> "parity-customer-owner".equals(r.get("username"))).hasSize(2);
    }

    @Test
    void linkingWithoutAdminRightsIsNotRunnable() {
        realmUsers.put("parity-customer-owner", "CUST-UNLINKED");
        adminForbidden = true;
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, ownerActors(), OWNER_ENV::get);

        assertThatThrownBy(() -> tokens.tokenFor("customer_owner", Map.of("customerId", TextNode.valueOf("CUST-AAAA0001")), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("403").hasMessageContaining("parity-customer-owner");
        assertThat(requests.stream().filter(r -> "password".equals(r.get("grant_type")))).isEmpty();
    }

    @Test
    void anUnknownRealmUserCannotBeLinked() {
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, ownerActors(), OWNER_ENV::get);

        assertThatThrownBy(() -> tokens.tokenFor("customer_owner", Map.of("customerId", TextNode.valueOf("CUST-AAAA0001")), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("parity-customer-owner");
    }

    @Test
    void aScenarioSubjectWithoutALinkStaysNotRunnable() {
        ActorRegistry actors = new ActorRegistry(Map.of("customer_owner", new Actor("customer_owner", List.of("customer"), null,
                "customerId", "fintechbankx-mobile", false)));
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, actors, OWNER_ENV::get);

        assertThatThrownBy(() -> tokens.tokenFor("customer_owner", Map.of("customerId", TextNode.valueOf("CUST-AAAA0001")), "svc"))
                .isInstanceOf(KeycloakTokenProvider.UnsupportedActorException.class)
                .hasMessageContaining("per-scenario subject");
        assertThat(requests).isEmpty();
        assertThat(adminCalls).isEmpty();
    }
}
