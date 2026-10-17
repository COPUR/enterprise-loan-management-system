package com.bank.parity.events;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One event as a side recorded it, before mapping. From the oracle (section 2.1): {@code seq} is the recorder's
 * sequence, {@code basis} {@code registered} or {@code published}, {@code type} the domain event class name and
 * {@code payload} its Jackson bean view. From a service outbox (section 2.2): {@code seq} is {@code created_seq},
 * {@code basis} {@code outbox}, {@code type} the public event type and {@code payload} the envelope.
 */
public record RecordedEvent(long seq, String basis, String type, String aggregateType, String aggregateId,
                            JsonNode payload) {
}
