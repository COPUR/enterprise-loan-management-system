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
            byte[] body = ("{\"access_token\":\"tok-" + requests.size() + "\"}").getBytes(StandardCharsets.UTF_8);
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
}
