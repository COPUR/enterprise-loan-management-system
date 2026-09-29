package com.enterprise.openfinance.connect;

import org.apache.kafka.connect.data.Schema;
import org.apache.kafka.connect.errors.DataException;
import org.apache.kafka.connect.sink.SinkRecord;
import org.apache.kafka.connect.source.SourceRecord;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Only values matching the event-id or LSN grammar may reach an exception message (HLD 11.5). */
class RecordDiagnosticsTest {

    private static final String EVENT_ID = "3f1c2b7a-8d4e-4f6a-9b2c-1e5d7a9c3b40";

    @Test
    void eventIdAcceptsOnlyCanonicalUuidStrings() {
        assertThat(RecordDiagnostics.eventId(EVENT_ID.toUpperCase(java.util.Locale.ROOT))).isEqualTo(EVENT_ID);
        assertThat(RecordDiagnostics.eventId("AE120001000000123456789")).isNull();
        assertThat(RecordDiagnostics.eventId(EVENT_ID + " ")).isNull();
        assertThat(RecordDiagnostics.eventId(java.util.UUID.fromString(EVENT_ID))).isNull();
        assertThat(RecordDiagnostics.eventId(null)).isNull();
    }

    @Test
    void lsnAcceptsOnlyPositiveIntegralNumbers() {
        assertThat(RecordDiagnostics.lsn(24_023_128L)).isEqualTo(24_023_128L);
        assertThat(RecordDiagnostics.lsn(42)).isEqualTo(42L);
        assertThat(RecordDiagnostics.lsn(0L)).isNull();
        assertThat(RecordDiagnostics.lsn(-1)).isNull();
        assertThat(RecordDiagnostics.lsn(42.5D)).isNull();
        assertThat(RecordDiagnostics.lsn("0/16B3748")).isNull();
        assertThat(RecordDiagnostics.lsn(null)).isNull();
    }

    @Test
    void sourceOffsetLsnIsReadOnlyFromSourceRecords() {
        assertThat(RecordDiagnostics.sourceOffsetLsn(new SourceRecord(Map.of("server", "opf"), Map.of("lsn", 7L),
                "opf.open_finance.event_outbox", Schema.STRING_SCHEMA, "{}"))).isEqualTo(7L);
        assertThat(RecordDiagnostics.sourceOffsetLsn(new SourceRecord(null, null,
                "opf.open_finance.event_outbox", Schema.STRING_SCHEMA, "{}"))).isNull();
        assertThat(RecordDiagnostics.sourceOffsetLsn(new SinkRecord("openfinance.provider.payment.v1", 0,
                Schema.STRING_SCHEMA, "PAY-1", Schema.STRING_SCHEMA, "{}", 7L))).isNull();
    }

    @Test
    void withContextKeepsTheOriginalWhenNothingIsKnown() {
        DataException original = new DataException("Contract is not allowed: openfinance.unknown:1");

        assertThat(RecordDiagnostics.withContext(original, null, null)).isSameAs(original);
        assertThat(RecordDiagnostics.withContext(original, EVENT_ID, null))
                .hasMessage("Contract is not allowed: openfinance.unknown:1 [eventId=" + EVENT_ID + "]")
                .hasCause(original);
    }
}
