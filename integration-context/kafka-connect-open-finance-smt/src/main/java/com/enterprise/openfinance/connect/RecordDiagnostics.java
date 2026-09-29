package com.enterprise.openfinance.connect;

import org.apache.kafka.connect.connector.ConnectRecord;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.source.SourceRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Identifies a rejected outbox record by its event id and replication LSN so operators can find the
 * row in PostgreSQL (HLD 17, 19.2). Only values that match the event-id or LSN grammar are echoed;
 * payload values never are (HLD 11.5).
 */
final class RecordDiagnostics {

    /** A canonical UUID, the form Debezium emits for the outbox {@code id} column. */
    static final Pattern EVENT_ID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private RecordDiagnostics() {
    }

    /** The lower-case event id, or {@code null} unless the value is a canonical UUID string. */
    static String eventId(Object candidate) {
        return candidate instanceof String text && EVENT_ID.matcher(text).matches()
                ? text.toLowerCase(Locale.ROOT)
                : null;
    }

    /** The LSN, or {@code null} unless the value is a positive integral number. */
    static Long lsn(Object candidate) {
        if (candidate instanceof Long || candidate instanceof Integer) {
            long value = ((Number) candidate).longValue();
            return value > 0 ? value : null;
        }
        return null;
    }

    /** The LSN of the task's source offset, which Debezium's PostgreSQL connector records per change. */
    static Long sourceOffsetLsn(ConnectRecord<?> record) {
        if (record instanceof SourceRecord source) {
            Map<String, ?> offset = source.sourceOffset();
            return offset == null ? null : lsn(offset.get("lsn"));
        }
        return null;
    }

    /**
     * Re-throws {@code exception} with a {@code [eventId=..., lsn=...]} suffix naming whichever
     * elements are known; the original exception becomes the cause.
     */
    static DataException withContext(DataException exception, String eventId, Long lsn) {
        List<String> context = new ArrayList<>(2);
        if (eventId != null) {
            context.add("eventId=" + eventId);
        }
        if (lsn != null) {
            context.add("lsn=" + lsn);
        }
        if (context.isEmpty()) {
            return exception;
        }
        return new DataException(exception.getMessage() + " [" + String.join(", ", context) + "]", exception);
    }
}
