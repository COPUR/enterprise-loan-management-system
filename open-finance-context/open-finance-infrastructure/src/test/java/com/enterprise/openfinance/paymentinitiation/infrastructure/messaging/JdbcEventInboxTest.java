package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class JdbcEventInboxTest {

    @Test
    void shouldTranslatePostgresConflictResultIntoClaimOutcome() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1, 0);
        JdbcEventInbox inbox = new JdbcEventInbox(jdbc);
        String eventId = "87396a5c-3acf-41bf-a82c-c5b01a3f7d15";

        assertThat(inbox.claim(eventId, "worker", Instant.parse("2026-08-02T10:00:00Z"))).isTrue();
        assertThat(inbox.claim(eventId, "worker", Instant.parse("2026-08-02T10:00:01Z"))).isFalse();
    }

    @Test
    void shouldSwallowDuplicateKeyViolationAsSuccessfulNoOp() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class)))
                .thenThrow(new DuplicateKeyException("duplicate inbox claim"));
        JdbcEventInbox inbox = new JdbcEventInbox(jdbc);

        assertThat(inbox.claim(
                "87396a5c-3acf-41bf-a82c-c5b01a3f7d15",
                "worker",
                Instant.parse("2026-08-02T10:00:00Z")
        )).isFalse();
    }
}
