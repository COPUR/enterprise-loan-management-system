package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@Tag("unit")
class JdbcDltAuditTrailTest {

    @Test
    void shouldPersistOnlyTransportAndTraceEvidence() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Instant now = Instant.parse("2026-08-02T12:00:00Z");
        JdbcDltAuditTrail audit = new JdbcDltAuditTrail(
                jdbc, Clock.fixed(now, ZoneOffset.UTC)
        );
        UUID eventId = UUID.fromString("87396a5c-3acf-41bf-a82c-c5b01a3f7d15");

        audit.record(
                eventId, "payment-worker", "openfinance.command.payment-execution.v1",
                2, 42L, IllegalStateException.class.getName(),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );

        verify(jdbc).update(
                contains("INSERT INTO open_finance.event_dlt_audit"),
                eq(eventId),
                eq("payment-worker"),
                eq("openfinance.command.payment-execution.v1"),
                eq(2),
                eq(42L),
                eq(IllegalStateException.class.getName()),
                eq("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"),
                eq(Timestamp.from(now))
        );
    }
}
