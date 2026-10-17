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

    @Test
    void aFanOutToAServiceWithoutAnOutboxIsRefused() {
        assertThatThrownBy(() -> OutboxStores.load(Path.of("src/test/resources/stores-invalid/fanout-unknown.yaml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("svc-demo").hasMessageContaining("svc-nowhere");
    }
}
