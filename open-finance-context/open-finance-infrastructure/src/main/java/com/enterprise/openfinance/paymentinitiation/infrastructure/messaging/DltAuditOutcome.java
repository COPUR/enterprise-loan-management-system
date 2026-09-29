package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

/**
 * What an event_dlt_audit write found. The table keeps one row per (event_id, consumer_group), and a
 * replay keeps the original event id (HLD 14.2), so a replayed command that dead-letters again maps
 * to the existing row. Its transport coordinates tell a new DLT arrival from a redelivery of the
 * same DLT record.
 */
public enum DltAuditOutcome {

    /** The first row for this event and consumer group. */
    RECORDED,

    /**
     * The event was already audited at other original coordinates: a replayed command dead-lettered
     * again. No row is added (the key is unchanged), but it is a new DLT arrival.
     */
    REPEAT_ARRIVAL,

    /** The same DLT record delivered again (identical original coordinates): nothing new happened. */
    REDELIVERED;

    /** A new DLT arrival is counted, logged at ERROR and paged (HLD 21.3); a redelivery is not. */
    public boolean isNewArrival() {
        return this != REDELIVERED;
    }
}
