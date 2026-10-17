package com.bank.parity.events;

import com.bank.parity.json.ExactJson;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/** The services side of a run is every configured outbox at once; a missing one makes the facet not compared. */
class CompositeEventSourceTest {

    private static EventSource part(String store, long position, RecordedEvent... window) {
        return new EventSource() {
            @Override
            public Watermark watermark() {
                return new Watermark(Map.of(store, position));
            }

            @Override
            public List<RecordedEvent> since(Watermark mark) {
                return List.of(window);
            }
        };
    }

    @Test
    void mergesTheWatermarksAndConcatenatesTheWindowsOfEveryPart() {
        RecordedEvent loan = new RecordedEvent(5, "outbox", "Lending.Loan.Disbursed.v1", "Loan", "L-1", ExactJson.parse("{}"));
        RecordedEvent credit = new RecordedEvent(9, "outbox", "Customer.Customer.CreditReserved.v1", "Customer", "C-1", ExactJson.parse("{}"));
        CompositeEventSource composite = new CompositeEventSource(
                Map.of("svc-ln-loan-lifecycle", part("svc-ln-loan-lifecycle", 4, loan), "svc-cus-profile-kyc", part("svc-cus-profile-kyc", 8, credit)),
                List.of());

        Watermark mark = composite.watermark();

        assertThat(mark.position("svc-ln-loan-lifecycle")).isEqualTo(4L);
        assertThat(mark.position("svc-cus-profile-kyc")).isEqualTo(8L);
        assertThat(composite.since(mark)).containsExactlyInAnyOrder(loan, credit);
        assertThat(composite.unavailable()).isEmpty();
    }

    @Test
    void aServiceWithoutADatabaseFlagMakesTheWholeSideUnavailableWithTheReason() {
        CompositeEventSource composite = new CompositeEventSource(Map.of("svc-ln-loan-lifecycle", part("svc-ln-loan-lifecycle", 1)),
                List.of("no --service-db for svc-cus-profile-kyc"));

        assertThat(composite.unavailable()).contains("no --service-db for svc-cus-profile-kyc");
        assertThat(new CompositeEventSource(Map.of(), List.of()).unavailable()).contains("no service outbox configured");
    }

    @Test
    void closesEveryClosablePart() {
        AtomicBoolean closed = new AtomicBoolean();
        final class ClosablePart implements EventSource, AutoCloseable {
            @Override
            public Watermark watermark() {
                return new Watermark(Map.of());
            }

            @Override
            public List<RecordedEvent> since(Watermark mark) {
                return List.of();
            }

            @Override
            public Optional<String> unavailable() {
                return Optional.of("outbox role refused");
            }

            @Override
            public void close() {
                closed.set(true);
            }
        }
        CompositeEventSource composite = new CompositeEventSource(Map.of("svc-x", new ClosablePart()), List.of());

        assertThat(composite.unavailable()).contains("outbox role refused");
        composite.close();

        assertThat(closed).isTrue();
    }
}
