package com.bank.parity.events;

import java.util.List;
import java.util.Optional;

/**
 * One side's domain-event recording (ADR-029 section 2.3). The runner takes a {@link #watermark()} before the
 * first step, plays each step on both sides, then {@link #read(Watermark) reads} the window until two
 * consecutive reads agree (or the settle time passes) and hands it to the mapping and the comparator; the next
 * window starts where that settled read {@link Window#end() ended}, so nothing committed between two reads is
 * in no window (round-12 re-check, r2).
 *
 * <p>Implementations: the oracle's {@code /__oracle/events} (basis {@code registered} or {@code published},
 * brief 2 section 2.1), a service outbox over JDBC ({@code OutboxEventSource}), a composite over every service
 * in a run, or {@link #empty(String)} for a side that records nothing (the legacy rows behind a migrated read).
 * A source that exists but cannot be compared in this run says why in {@link #unavailable()}: the scenario's
 * events facet is then NOT_COMPARED with that reason, never silently MATCH.
 */
public interface EventSource {

    /** The current position of every store this source reads; later windows start after it. */
    Watermark watermark();

    /** Every event recorded after {@code mark}, in recording order; empty when nothing happened. */
    List<RecordedEvent> since(Watermark mark);

    /** One read of a window: its events, and where the read ended, which is where the next window starts. */
    record Window(List<RecordedEvent> events, Watermark end) {
        public Window {
            events = List.copyOf(events);
        }
    }

    /**
     * The events after {@code from} and the position the read ended at: {@code from} advanced to the highest
     * sequence read on the one store this source reads, unchanged when nothing was read. A source over several
     * stores (the composite) overrides this: it cannot tell from the events which store they came from.
     */
    default Window read(Watermark from) {
        List<RecordedEvent> events = since(from);
        if (events.isEmpty()) {
            return new Window(events, from);
        }
        long top = events.stream().mapToLong(RecordedEvent::seq).max().orElseThrow();
        java.util.Map<String, Long> positions = new java.util.TreeMap<>(from.positions());
        positions.replaceAll((store, position) -> Math.max(position, top));
        return new Window(events, new Watermark(positions));
    }

    /**
     * Why this side's events cannot be compared in this run ({@code oracle recorder off},
     * {@code no --service-db for svc-cus-profile-kyc}); empty when they can.
     */
    default Optional<String> unavailable() {
        return Optional.empty();
    }

    /** What the report names as the source ({@code oracle http://...}, {@code outbox sc_ln_loan_lifecycle.outbox_event}). */
    default String describe() {
        return getClass().getSimpleName();
    }

    /**
     * Why this side records nothing by declaration ({@code no outbox declared for svc-of-atm-directory}): the
     * window is compared and is empty by design, not for want of a store; empty when the side reads a store.
     */
    default Optional<String> silentByDeclaration() {
        return Optional.empty();
    }

    /** A side that records nothing and is still compared: any event on the other side is a difference. */
    static EventSource empty(String description) {
        return new EventSource() {
            @Override
            public Watermark watermark() {
                return new Watermark(java.util.Map.of());
            }

            @Override
            public List<RecordedEvent> since(Watermark mark) {
                return List.of();
            }

            @Override
            public String describe() {
                return description;
            }

            @Override
            public Optional<String> silentByDeclaration() {
                return Optional.of(description);
            }
        };
    }

    /** A side whose events cannot be compared in this run, with the reason the report states. */
    static EventSource unavailable(String reason) {
        return new EventSource() {
            @Override
            public Watermark watermark() {
                return new Watermark(java.util.Map.of());
            }

            @Override
            public List<RecordedEvent> since(Watermark mark) {
                return List.of();
            }

            @Override
            public Optional<String> unavailable() {
                return Optional.of(reason);
            }

            @Override
            public String describe() {
                return "unavailable: " + reason;
            }
        };
    }
}
