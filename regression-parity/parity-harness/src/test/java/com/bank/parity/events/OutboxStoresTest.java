package com.bank.parity.events;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Review M2: a service that writes through another service (the loan service reserves credit on the customer
 * service) fans out to that service's outbox; stores.yaml declares it so a run reads every outbox a step can reach.
 */
class OutboxStoresTest {

    @Test
    void loadsTheFanOutPerOutbox() {
        OutboxStores stores = OutboxStores.load(Path.of("src/test/resources/stores-fixture/fanout.yaml"));

        assertThat(stores.outbox("svc-demo").orElseThrow().fanOut()).containsExactly("svc-other");
        assertThat(stores.outbox("svc-other").orElseThrow().fanOut()).isEmpty();
        assertThat(stores.outbox("svc-demo").orElseThrow().table()).isEqualTo("sc_demo.outbox_event");
    }

    @Test
    void theOutboxesAStepCanReachAreTheCalledServicesPlusTheirFanOutClosure() {
        OutboxStores stores = OutboxStores.load(Path.of("src/test/resources/stores-fixture/fanout.yaml"));

        assertThat(stores.reachableFrom(java.util.Set.of("svc-third"))).containsExactly("svc-third", "svc-demo", "svc-other");
        assertThat(stores.reachableFrom(java.util.Set.of("svc-other"))).containsExactly("svc-other");
        assertThat(stores.reachableFrom(java.util.Set.of("svc-none"))).as("a called service without an outbox").isEmpty();
        assertThat(stores.fannedOutBy("svc-other", java.util.Set.of("svc-demo", "svc-third"))).containsExactly("svc-demo");
    }

    /**
     * A service that has no outbox at all (the open-data and read-side open-finance services) is declared
     * {@code none}: a run calling it compares its empty window instead of saying "no outbox configured", and a
     * fan-out to it is a mistake since it can leave no row.
     */
    @Test
    void aServiceMayDeclareThatItHasNoOutbox() {
        OutboxStores stores = OutboxStores.load(Path.of("src/test/resources/stores-fixture/none.yaml"));

        assertThat(stores.outbox("svc-quiet")).isEmpty();
        assertThat(stores.declaresNone("svc-quiet")).isTrue();
        assertThat(stores.declaresNone("svc-demo")).isFalse();
        assertThat(stores.declaresNone("svc-unknown")).isFalse();
        assertThat(stores.withoutOutbox()).containsExactly("svc-quiet");
        assertThat(stores.outboxes()).containsOnlyKeys("svc-demo", "svc-other");
        assertThat(stores.reachableFrom(java.util.Set.of("svc-quiet", "svc-demo"))).containsExactly("svc-demo", "svc-other");
        assertThatThrownBy(() -> OutboxStores.load(Path.of("src/test/resources/stores-invalid/fanout-to-none.yaml")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("svc-quiet");
    }

    @Test
    void aFanOutToAServiceWithoutAnOutboxIsRefused() {
        assertThatThrownBy(() -> OutboxStores.load(Path.of("src/test/resources/stores-invalid/fanout-unknown.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("svc-demo").hasMessageContaining("svc-nowhere");
    }
}
