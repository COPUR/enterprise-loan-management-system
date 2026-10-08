package com.bank.parity.auth;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Env names follow the ephemeral-env FBX_ENV_FILE (cicd-templates PR #11). */
class KeycloakTokenProviderTest {

    private HttpServer keycloak;
    private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    private String tokenEndpoint;
    private final List<String> dpopHeaders = new CopyOnWriteArrayList<>();
    private volatile boolean realmBindsDpop = true;

    @BeforeEach
    void start() throws Exception {
        keycloak = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        keycloak.createContext("/realms/fintechbankx/protocol/openid-connect/token", ex -> {
            Map<String, String> form = new HashMap<>();
            for (String pair : new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
                String[] kv = pair.split("=", 2);
                form.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
            }
            requests.add(form);
            String proof = ex.getRequestHeaders().getFirst("DPoP");
            dpopHeaders.add(proof == null ? "" : proof);
            String type = proof != null && realmBindsDpop ? "DPoP" : "Bearer";
            byte[] body = ("{\"access_token\":\"tok-" + requests.size() + "\",\"token_type\":\"" + type + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        keycloak.start();
        tokenEndpoint = "http://127.0.0.1:" + keycloak.getAddress().getPort() + "/realms/fintechbankx/protocol/openid-connect/token";
    }

    @AfterEach
    void stop() {
        keycloak.stop(0);
    }

    private ActorRegistry actors() {
        return new ActorRegistry(Map.of(
                "banker", new Actor("banker", List.of("banker"), "banker-1", null, "fintechbankx-web", false),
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

        assertThat(tokens.tokenFor("banker", Map.of(), "svc-ln-loan-lifecycle")).contains("tok-1");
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

    private ActorRegistry tppActors() {
        return new ActorRegistry(Map.of("tpp", new Actor("tpp", List.of("customer"), "PSU-001", null, "TPP-001", false,
                true, List.of("read_accounts"))));
    }

    @Test
    void dpopActorsSendAProofWithTheTokenRequestAndGetABoundToken() throws Exception {
        Map<String, String> env = Map.of("PARITY_PASSWORD_TPP", "pw");
        KeycloakTokenProvider tokens = new KeycloakTokenProvider(tokenEndpoint, tppActors(), env::get);

        AccessToken token = tokens.accessTokenFor("tpp", Map.of(), "svc-of-personal-financial-data").orElseThrow();

        assertThat(token.value()).isEqualTo("tok-1");
        assertThat(token.dpopKey()).isNotNull();
        com.nimbusds.jwt.SignedJWT proof = com.nimbusds.jwt.SignedJWT.parse(dpopHeaders.getFirst());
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
        keycloak.removeContext("/realms/fintechbankx/protocol/openid-connect/token");
        keycloak.createContext("/realms/fintechbankx/protocol/openid-connect/token", ex -> {
            byte[] body = "{\"error\":\"invalid_client\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(401, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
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
}
