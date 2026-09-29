package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.support.RequireDockerInCi;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(RequireDockerInCi.class)
@Testcontainers
@Tag("integration")
class JdbcDltAuditTrailIntegrationTest {

    private static final Instant OBSERVED_AT = Instant.parse("2026-08-02T12:00:00Z");
    private static final String TOPIC = "openfinance.command.payment-execution.v1";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("openfinance")
                    .withUsername("openfinance")
                    .withPassword("openfinance");

    private static JdbcTemplate jdbc;

    private JdbcDltAuditTrail audit;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/openfinance")
                .load()
                .migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void cleanAuditTrail() {
        jdbc.update("DELETE FROM open_finance.event_dlt_audit");
        audit = new JdbcDltAuditTrail(jdbc, Clock.fixed(OBSERVED_AT, ZoneOffset.UTC));
    }

    @Test
    void shouldPersistOneRowPerEventAndConsumerGroup() {
        UUID eventId = UUID.fromString("87396a5c-3acf-41bf-a82c-c5b01a3f7d15");

        assertThat(audit.record(eventId, "payment-worker", TOPIC, 2, 42L,
                IllegalStateException.class.getName(), TRACEPARENT))
                .as("first observation of the dead letter").isEqualTo(DltAuditOutcome.RECORDED);
        assertThat(audit.record(eventId, "payment-worker", TOPIC, 2, 42L,
                IllegalStateException.class.getName(), TRACEPARENT))
                .as("a redelivery is deduplicated and must not be counted again")
                .isEqualTo(DltAuditOutcome.REDELIVERED);

        assertThat(rows(eventId)).isOne();
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT * FROM open_finance.event_dlt_audit WHERE event_id = ?", eventId
        );
        assertThat(row)
                .containsEntry("consumer_group", "payment-worker")
                .containsEntry("original_topic", TOPIC)
                .containsEntry("original_partition", 2)
                .containsEntry("original_offset", 42L)
                .containsEntry("exception_type", IllegalStateException.class.getName())
                .containsEntry("traceparent", TRACEPARENT);
        assertThat(jdbc.queryForObject(
                "SELECT observed_at FROM open_finance.event_dlt_audit WHERE event_id = ?",
                OffsetDateTime.class,
                eventId
        ).toInstant()).isEqualTo(OBSERVED_AT);

        audit.record(eventId, "payment-reconciliation", TOPIC, 2, 42L,
                IllegalStateException.class.getName(), null);

        assertThat(rows(eventId)).isEqualTo(2);
    }

    /**
     * A replay keeps the original event id (HLD 14.2, runbook DLT Triage): when the replayed command
     * dead-letters again at a new offset, the row stays as the first arrival's evidence, but the
     * outcome reports a new arrival so the listener counts and pages it (HLD 21.3).
     */
    @Test
    void shouldReportARepeatArrivalWhenTheSameEventDeadLettersAgainAtNewCoordinates() {
        UUID eventId = UUID.fromString("5f0b7c7e-5b3e-4a57-9d0b-8f1b8f0f5a11");

        assertThat(audit.record(eventId, "payment-worker", TOPIC, 0, 7L,
                IllegalStateException.class.getName(), null)).isEqualTo(DltAuditOutcome.RECORDED);
        assertThat(audit.record(eventId, "payment-worker", TOPIC, 0, 19L,
                IllegalStateException.class.getName(), null)).isEqualTo(DltAuditOutcome.REPEAT_ARRIVAL);
        assertThat(audit.record(eventId, "payment-worker", TOPIC, 0, 7L,
                IllegalStateException.class.getName(), null)).isEqualTo(DltAuditOutcome.REDELIVERED);

        assertThat(rows(eventId)).isOne();
        assertThat(jdbc.queryForObject(
                "SELECT original_offset FROM open_finance.event_dlt_audit WHERE event_id = ?",
                Long.class, eventId))
                .as("the stored row keeps the first arrival's coordinates")
                .isEqualTo(7L);
    }

    @Test
    void shouldTreatAnUnknownCoordinatesRedeliveryAsTheSameRecord() {
        UUID eventId = UUID.fromString("0a3e7a8c-2b1d-4c5e-9f60-7d8e9f0a1b2c");

        assertThat(audit.record(eventId, "payment-worker", null, null, null, null, null))
                .isEqualTo(DltAuditOutcome.RECORDED);
        assertThat(audit.record(eventId, "payment-worker", null, null, null, null, null))
                .isEqualTo(DltAuditOutcome.REDELIVERED);
    }

    @Test
    void shouldRejectNegativeKafkaCoordinates() {
        UUID eventId = UUID.fromString("41d0273b-d13a-4bcf-bc7e-f8f539988329");

        assertThatThrownBy(() -> audit.record(eventId, "payment-worker", TOPIC, -1, 0L,
                IllegalStateException.class.getName(), null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> audit.record(eventId, "payment-worker", TOPIC, 0, -1L,
                IllegalStateException.class.getName(), null))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(rows(eventId)).isZero();
    }

    private static int rows(UUID eventId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM open_finance.event_dlt_audit WHERE event_id = ?",
                Integer.class,
                eventId
        );
    }
}
