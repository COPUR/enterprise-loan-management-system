package com.bank.parity.oracle.events;

import com.bank.shared.kernel.domain.DomainEvent;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Append-only record of the monolith's domain events while the oracle serves a parity run. Active only with
 * {@code oracle.parity-endpoints.enabled=true}.
 * <ul>
 *   <li>{@code published}: every {@link DomainEvent} the monolith's in-process bus carries (today only the
 *       customer adapter publishes: {@code JpaCustomerRepository.save}, mirrored by the oracle's in-memory one).</li>
 *   <li>{@code registered}: events an aggregate added that the monolith never publishes or clears (loan and
 *       payment). The repository hooks hand over the aggregate's whole event list after each save; the recorder
 *       keeps how many it has seen per aggregate and records only the new tail, so a re-saved aggregate never
 *       repeats an event. Identity is by position: {@code DomainEvent.getEventId()} defaults to a fresh UUID per
 *       call, so it cannot be used.</li>
 * </ul>
 * Payloads are the Jackson bean view of the event: BigDecimals as JSON numbers with their scale kept (a reader
 * needs {@code USE_BIG_DECIMAL_FOR_FLOATS} and {@code STRIP_TRAILING_BIGDECIMAL_ZEROES} off to keep it too),
 * {@code java.time} as ISO strings, no {@code isX()} predicates, and without the volatile {@code eventId},
 * {@code occurredOn} (and {@code eventType}, which is the {@code type} field).
 */
@Component
@ConditionalOnProperty(prefix = "oracle.parity-endpoints", name = "enabled", havingValue = "true")
public class OracleEventRecorder {

    @JsonIgnoreProperties({"eventId", "occurredOn", "eventType"})
    private abstract static class DomainEventView {
    }

    private final ObjectMapper mapper;
    private final List<RecordedEvent> events = new ArrayList<>();
    private final Map<String, Integer> seenPerAggregate = new HashMap<>();

    public OracleEventRecorder(ObjectMapper springMapper) {
        this.mapper = springMapper.copy()
                .addMixIn(DomainEvent.class, DomainEventView.class)
                .enable(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE)
                // Jackson's tree model strips trailing zeros by default (100.00 -> 1E+2); money keeps its scale
                .configure(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false);
    }

    /** Basis {@code published}: anything the monolith's {@code DomainEventPublisher} put on the bus. */
    @EventListener
    public void onPublished(DomainEvent event) {
        AggregateRef ref = AggregateRef.of(event);
        append(RecordedEvent.PUBLISHED, event, ref.type(), ref.id());
    }

    /**
     * Basis {@code registered}: {@code allEvents} is the aggregate's full, never-cleared event list after a save;
     * only the events beyond what this recorder already saw for {@code aggregateType/aggregateId} are recorded.
     * The list holds {@link DomainEvent}s (loan, payment) or plain objects (the AmanahFi Account registers event
     * classes with no common interface, AC-01); a plain object is typed by its simple class name.
     */
    public synchronized void recordRegistered(String aggregateType, String aggregateId, List<?> allEvents) {
        String key = aggregateType + "/" + aggregateId;
        int seen = seenPerAggregate.getOrDefault(key, 0);
        for (int i = seen; i < allEvents.size(); i++) {
            append(RecordedEvent.REGISTERED, allEvents.get(i), aggregateType, aggregateId);
        }
        seenPerAggregate.put(key, Math.max(seen, allEvents.size()));
    }

    private synchronized void append(String basis, Object event, String aggregateType, String aggregateId) {
        String type = event instanceof DomainEvent domainEvent ? domainEvent.getEventType() : event.getClass().getSimpleName();
        events.add(new RecordedEvent(events.size() + 1L, basis, type, aggregateType, aggregateId, mapper.valueToTree(event)));
    }

    /** The seq of the last recorded event (0 when nothing was recorded). */
    public synchronized long watermark() {
        return events.size();
    }

    /** Events with {@code seq > since}, in seq order. */
    public synchronized List<RecordedEvent> since(long since) {
        int from = (int) Math.max(0, Math.min(since, events.size()));
        return List.copyOf(events.subList(from, events.size()));
    }

    /** Which aggregate a published event belongs to: by its id getter, loan before payment before customer. */
    record AggregateRef(String type, String id) {
        private static final String[][] GETTERS = {
                {"getLoanId", "Loan"}, {"getPaymentId", "Payment"}, {"getCustomerId", "Customer"}};

        static AggregateRef of(DomainEvent event) {
            for (String[] getter : GETTERS) {
                try {
                    Method m = event.getClass().getMethod(getter[0]);
                    Object id = m.invoke(event);
                    if (id != null) {
                        Method value = id.getClass().getMethod("getValue");
                        return new AggregateRef(getter[1], String.valueOf(value.invoke(id)));
                    }
                } catch (ReflectiveOperationException ignored) {
                    // no such getter on this event: try the next aggregate
                }
            }
            return new AggregateRef(null, null);
        }
    }
}
