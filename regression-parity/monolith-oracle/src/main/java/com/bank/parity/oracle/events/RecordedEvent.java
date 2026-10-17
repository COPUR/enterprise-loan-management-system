package com.bank.parity.oracle.events;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One recorded domain event as served at {@code GET /__oracle/events}. {@code seq} starts at 1 and never
 * repeats; {@code basis} is {@code published} (carried by the monolith's in-process bus) or {@code registered}
 * (added by an aggregate the monolith never publishes); {@code type} is the event's simple class name;
 * {@code payload} is the Jackson bean view of the event without the volatile {@code eventId}/{@code occurredOn}.
 */
public record RecordedEvent(long seq, String basis, String type, String aggregateType, String aggregateId,
                            JsonNode payload) {

    public static final String PUBLISHED = "published";
    public static final String REGISTERED = "registered";
}
