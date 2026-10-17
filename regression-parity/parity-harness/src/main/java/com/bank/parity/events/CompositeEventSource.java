package com.bank.parity.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The services side of a run: every configured service's outbox read on every step, because one command fans out
 * (a loan disbursement reserves credit on the customer service). Unavailable, with the reasons, when a service the
 * run calls has an outbox in stores.yaml but no {@code --service-db}: then no scenario's events are compared.
 */
public final class CompositeEventSource implements EventSource, AutoCloseable {

    private final Map<String, EventSource> parts;
    private final List<String> missing;

    /** @param missing why some service cannot be read ({@code no --service-db for svc-cus-profile-kyc}) */
    public CompositeEventSource(Map<String, EventSource> parts, List<String> missing) {
        this.parts = Collections.unmodifiableMap(new LinkedHashMap<>(parts));
        this.missing = List.copyOf(missing);
    }

    @Override
    public Watermark watermark() {
        Map<String, Long> positions = new TreeMap<>();
        parts.values().forEach(p -> positions.putAll(p.watermark().positions()));
        return new Watermark(positions);
    }

    @Override
    public List<RecordedEvent> since(Watermark mark) {
        List<RecordedEvent> out = new ArrayList<>();
        parts.values().forEach(p -> out.addAll(p.since(mark)));
        return out;
    }

    @Override
    public Optional<String> unavailable() {
        List<String> reasons = new ArrayList<>(missing);
        parts.values().forEach(p -> p.unavailable().ifPresent(reasons::add));
        if (parts.isEmpty() && reasons.isEmpty()) {
            reasons.add("no service outbox configured");
        }
        return reasons.isEmpty() ? Optional.empty() : Optional.of(String.join("; ", reasons));
    }

    @Override
    public String describe() {
        return parts.values().stream().map(EventSource::describe).toList().toString();
    }

    @Override
    public void close() {
        parts.values().forEach(p -> {
            if (p instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception e) {
                    // the run is over
                }
            }
        });
    }
}
