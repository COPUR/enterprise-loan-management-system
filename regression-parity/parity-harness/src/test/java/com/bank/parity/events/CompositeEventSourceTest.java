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

    /**
     * Round-12 re-check, r2: a window read says where it ended, per store, so the next window starts there. The
     * composite hands each part only its own store's position and advances only that store: a loan outbox at
     * sequence 40 must not move the customer outbox's position, and a store that read nothing stays put.
     */
    @Test
    void aReadEndsWhereEachStoresOwnReadEndedAndNeverAdvancesAnotherStore() {
        RecordedEvent loan = new RecordedEvent(40, "outbox", "Lending.Loan.Disbursed.v1", "Loan", "L-1", ExactJson.parse("{}"));
        List<Watermark> handed = new java.util.ArrayList<>();
        EventSource loans = new EventSource() {
            @Override
            public Watermark watermark() {
                return new Watermark(Map.of("svc-ln-loan-lifecycle", 4L));
            }

            @Override
            public List<RecordedEvent> since(Watermark mark) {
                handed.add(mark);
                return List.of(loan);
            }
        };
        EventSource customers = new EventSource() {
            @Override
            public Watermark watermark() {
                return new Watermark(Map.of("svc-cus-profile-kyc", 8L));
            }

            @Override
            public List<RecordedEvent> since(Watermark mark) {
                handed.add(mark);
                return List.of();
            }
        };
        CompositeEventSource composite = new CompositeEventSource(
                Map.of("svc-ln-loan-lifecycle", loans, "svc-cus-profile-kyc", customers), List.of());

        Watermark from = composite.watermark();
        EventSource.Window window = composite.read(from);

        assertThat(window.events()).containsExactly(loan);
        assertThat(window.end().position("svc-ln-loan-lifecycle")).as("advanced to the highest sequence read").isEqualTo(40L);
        assertThat(window.end().position("svc-cus-profile-kyc")).as("nothing read: unchanged").isEqualTo(8L);
        assertThat(handed).allSatisfy(mark -> assertThat(mark.positions()).as("each part sees only its own store").hasSize(1));
        // a single-store source's default read: the same rule
        assertThat(loans.read(new Watermark(Map.of("svc-ln-loan-lifecycle", 4L))).end().position("svc-ln-loan-lifecycle")).isEqualTo(40L);
        assertThat(customers.read(new Watermark(Map.of("svc-cus-profile-kyc", 8L))).end()).isEqualTo(new Watermark(Map.of("svc-cus-profile-kyc", 8L)));
    }

    @Test
    void aServiceWithoutADatabaseFlagMakesTheWholeSideUnavailableWithTheReason() {
        CompositeEventSource composite = new CompositeEventSource(Map.of("svc-ln-loan-lifecycle", part("svc-ln-loan-lifecycle", 1)),
                List.of("no --service-db for svc-cus-profile-kyc"));

        assertThat(composite.unavailable()).contains("no --service-db for svc-cus-profile-kyc");
        assertThat(new CompositeEventSource(Map.of(), List.of()).unavailable()).contains("no service outbox configured");
    }

    /** A run whose called services all declare no outbox compares their empty window: available, and says why it is empty. */
    @Test
    void calledServicesThatDeclareNoOutboxMakeAnEmptyButAvailableSide() {
        CompositeEventSource quiet = new CompositeEventSource(Map.of(), List.of(), List.of("svc-quiet"));
        CompositeEventSource mixed = new CompositeEventSource(Map.of("svc-ln-loan-lifecycle", part("svc-ln-loan-lifecycle", 1)),
                List.of(), List.of("svc-quiet"));

        assertThat(quiet.unavailable()).isEmpty();
        assertThat(quiet.since(quiet.watermark())).isEmpty();
        assertThat(quiet.silentByDeclaration()).hasValue("no outbox declared for svc-quiet");
        assertThat(quiet.describe()).contains("svc-quiet");
        assertThat(mixed.unavailable()).isEmpty();
        assertThat(mixed.silentByDeclaration()).as("a side with an outbox to read is not silent").isEmpty();
        assertThat(new CompositeEventSource(Map.of(), List.of(), List.of()).unavailable()).contains("no service outbox configured");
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
