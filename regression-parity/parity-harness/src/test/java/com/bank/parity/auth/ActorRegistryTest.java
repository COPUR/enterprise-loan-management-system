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
}
