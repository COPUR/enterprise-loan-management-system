package com.bank.parity.run;

import com.bank.parity.events.EventSource;
import com.bank.parity.events.RecordedEvent;
import com.bank.parity.events.Watermark;
import com.bank.parity.json.ExactJson;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Scripted recorder: tests append events as the fake targets play steps. {@code arriveLate(n)} hides the last n
 * events from the first read after the watermark (taken once, before the first step: later windows start where the
 * previous settled read ended) and reveals one more per read, so the settle loop is exercised.
 */
final class FakeEventSource implements EventSource {

    private final String name;
    private final List<RecordedEvent> events = new ArrayList<>();
    private final String unavailable;
    private int late;
    private int hidden;
    int reads;

    FakeEventSource(String name) {
        this(name, null);
    }

    private FakeEventSource(String name, String unavailable) {
        this.name = name;
        this.unavailable = unavailable;
    }

    static FakeEventSource unavailable(String reason) {
        return new FakeEventSource("off", reason);
    }

    FakeEventSource arriveLate(int n) {
        this.late = n;
        return this;
    }

    FakeEventSource record(String basis, String type, String aggregateType, String aggregateId, String payload) {
        events.add(new RecordedEvent(events.size() + 1L, basis, type, aggregateType, aggregateId, ExactJson.parse(payload)));
        return this;
    }

    /** Like the real sources, a recorder that is off has no watermark to give: asking is a programming error. */
    private void mustBeAvailable() {
        if (unavailable != null) {
            throw new IllegalStateException("fake " + name + ": " + unavailable);
        }
    }

    @Override
    public Watermark watermark() {
        mustBeAvailable();
        hidden = late;
        return new Watermark(Map.of(name, (long) events.size()));
    }

    @Override
    public List<RecordedEvent> since(Watermark mark) {
        mustBeAvailable();
        reads++;
        int from = mark.positions().get(name).intValue();
        int to = Math.max(from, events.size() - hidden);
        if (hidden > 0) {
            hidden--;
        }
        return List.copyOf(events.subList(from, to));
    }

    @Override
    public Optional<String> unavailable() {
        return Optional.ofNullable(unavailable);
    }

    @Override
    public String describe() {
        return "fake " + name;
    }
}
