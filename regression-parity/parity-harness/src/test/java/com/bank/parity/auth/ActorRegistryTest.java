package com.bank.parity.auth;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActorRegistryTest {

    @Test
    void loadsActorsFromYaml() {
        ActorRegistry registry = ActorRegistry.load(Path.of("src/test/resources/actors-fixture.yaml"));

        Actor customer = registry.actor("customer");
        assertThat(customer.roles()).containsExactly("customer");
        assertThat(customer.subjectVariable()).isEqualTo("customerId");
        assertThat(registry.actor("svc-loan").clientId()).isEqualTo("svc-ln-loan-lifecycle");
        assertThat(registry.actor("anonymous").anonymous()).isTrue();
        assertThat(registry.actor("banker").dpop()).isFalse();
        assertThat(registry.actor("banker").scopes()).isEmpty();
    }

    @Test
    void tppActorsCanAskForDpopBoundTokensAndScopes() {
        Actor tpp = ActorRegistry.load(Path.of("src/test/resources/actors-fixture.yaml")).actor("tpp-psu");

        assertThat(tpp.dpop()).isTrue();
        assertThat(tpp.scopes()).containsExactly("read_accounts", "read_balances");
        assertThat(tpp.clientId()).isEqualTo("TPP-001");
    }

    @Test
    void unknownActorFails() {
        ActorRegistry registry = ActorRegistry.load(Path.of("src/test/resources/actors-fixture.yaml"));

        assertThatThrownBy(() -> registry.actor("nobody")).hasMessageContaining("nobody");
    }

    @Test
    void actorsNameWhereTheRealmKeepsTheirSecretsNeverTheSecrets() {
        ActorRegistry registry = ActorRegistry.load(Path.of("src/test/resources/actors-fixture.yaml"));

        KeycloakBinding tpp = registry.actor("tpp-keycloak").keycloak();
        assertThat(tpp.privateKeyJwt()).isTrue();
        assertThat(tpp.clientIdEnv()).isEqualTo("PARITY_TPP_CLIENT_ID");
        assertThat(tpp.clientKeyEnv()).isEqualTo("PARITY_TPP_PRIVATE_JWK");
        assertThat(tpp.scopes()).containsExactly("parity-psu-PSU-001");
        assertThat(registry.actor("owner").keycloak().linkCustomerId()).isTrue();
        assertThat(registry.actor("banker").keycloak()).isNull();
    }

    @Test
    void aKeyPastedIntoTheCatalogIsRefused() {
        assertThatThrownBy(() -> new KeycloakBinding("PARITY_TPP_CLIENT_ID", "{\"kty\":\"RSA\",\"d\":\"secret\"}", null,
                null, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("environment variable name")
                .hasMessageNotContaining("secret");
        assertThatThrownBy(() -> new KeycloakBinding(null, "PARITY_TPP_PRIVATE_JWK", null, null, false))
                .hasMessageContaining("clientIdEnv");
    }
}
