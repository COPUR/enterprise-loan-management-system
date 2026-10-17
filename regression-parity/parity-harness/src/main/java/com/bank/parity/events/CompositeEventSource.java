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
 * run calls has an outbox in stores.yaml but no {@code --service-db}: then no scenario's events are compared. A
 * run calling only services declared {@code none} there reads nothing and is still available: their window is
 * empty by declaration ({@link #silentByDeclaration()}).
 */
public final class CompositeEventSource implements EventSource, AutoCloseable {

    private final Map<String, EventSource> parts;
    private final List<String> missing;
    private final List<String> withoutOutbox;
    /** The stores each part's watermark names, learnt from the parts' own watermarks (a read hands each part only its own). */
    private final Map<String, java.util.Set<String>> storesOf = new LinkedHashMap<>();

    /** @param missing why some service cannot be read ({@code no --service-db for svc-cus-profile-kyc}) */
    public CompositeEventSource(Map<String, EventSource> parts, List<String> missing) {
        this(parts, missing, List.of());
    }

    /**
     * @param withoutOutbox the called services stores.yaml declares {@code none} for: they record nothing, so a run
     *                      calling only them compares an empty window instead of lacking a source
     */
    public CompositeEventSource(Map<String, EventSource> parts, List<String> missing, List<String> withoutOutbox) {
        this.parts = Collections.unmodifiableMap(new LinkedHashMap<>(parts));
        this.missing = List.copyOf(missing);
        this.withoutOutbox = List.copyOf(withoutOutbox);
    }

    @Override
    public synchronized Watermark watermark() {
        Map<String, Long> positions = new TreeMap<>();
        parts.forEach((id, p) -> {
            Watermark mark = p.watermark();
            storesOf.put(id, mark.positions().keySet());
            positions.putAll(mark.positions());
        });
        return new Watermark(positions);
    }

    @Override
    public List<RecordedEvent> since(Watermark mark) {
        List<RecordedEvent> out = new ArrayList<>();
        parts.values().forEach(p -> out.addAll(p.since(mark)));
        return out;
    }

    /** Each part reads from its own stores' positions and advances only those; the ends merge as the watermarks do. */
    @Override
    public synchronized Window read(Watermark from) {
        List<RecordedEvent> events = new ArrayList<>();
        Map<String, Long> positions = new TreeMap<>(from.positions());
        for (Map.Entry<String, EventSource> part : parts.entrySet()) {
            java.util.Set<String> stores = storesOf.get(part.getKey());
            if (stores == null) {
                stores = part.getValue().watermark().positions().keySet();
                storesOf.put(part.getKey(), stores);
            }
            Map<String, Long> own = new TreeMap<>();
            stores.forEach(store -> own.put(store, from.position(store)));
            Window window = part.getValue().read(new Watermark(own));
            events.addAll(window.events());
            positions.putAll(window.end().positions());
        }
        return new Window(events, new Watermark(positions));
    }

    @Override
    public Optional<String> unavailable() {
        List<String> reasons = new ArrayList<>(missing);
        parts.values().forEach(p -> p.unavailable().ifPresent(reasons::add));
        if (parts.isEmpty() && reasons.isEmpty() && withoutOutbox.isEmpty()) {
            reasons.add("no service outbox configured");
        }
        return reasons.isEmpty() ? Optional.empty() : Optional.of(String.join("; ", reasons));
    }

    @Override
    public Optional<String> silentByDeclaration() {
        return parts.isEmpty() && !withoutOutbox.isEmpty() ? Optional.of(noOutbox()) : Optional.empty();
    }

    private String noOutbox() {
        return "no outbox declared for " + String.join(", ", withoutOutbox);
    }

    @Override
    public String describe() {
        List<String> names = new ArrayList<>(parts.values().stream().map(EventSource::describe).toList());
        if (!withoutOutbox.isEmpty()) {
            names.add(noOutbox());
        }
        return names.toString();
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
