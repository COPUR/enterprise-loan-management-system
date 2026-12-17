package com.bank.loan.infrastructure.external;

import com.bank.loan.application.LoanRestructuringIdempotencyStore;
import com.bank.loan.application.dto.LoanResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JpaLoanRestructuringIdempotencyAdapterTest {

    @Test
    void fallbackStoreShouldBeAtomicAndSupportRollbackReleaseWhenEntityManagerAbsent() {
        JpaLoanRestructuringIdempotencyAdapter adapter = new JpaLoanRestructuringIdempotencyAdapter();
        LoanResponse sample = sampleResponse("LOAN-RS-IDEM-1");

        assertThat(adapter.acquire("CUST-1:LOAN-RS-IDEM-1:k1", "fp1").replay()).isFalse();
        assertThatThrownBy(() -> adapter.acquire("CUST-1:LOAN-RS-IDEM-1:k1", "fp1"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("in progress");

        adapter.complete("CUST-1:LOAN-RS-IDEM-1:k1", "fp1", sample);
        LoanRestructuringIdempotencyStore.Reservation replay =
            adapter.acquire("CUST-1:LOAN-RS-IDEM-1:k1", "fp1");
        assertThat(replay.replay()).isTrue();
        assertThat(replay.response().loanId()).isEqualTo("LOAN-RS-IDEM-1");

        assertThatThrownBy(() -> adapter.acquire("CUST-1:LOAN-RS-IDEM-1:k1", "fp2"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("different loan restructuring");

        adapter.releaseRolledBack("CUST-1:LOAN-RS-IDEM-1:k1", "fp1");
        assertThat(adapter.acquire("CUST-1:LOAN-RS-IDEM-1:k1", "fp1").replay()).isFalse();
        adapter.release("CUST-1:LOAN-RS-IDEM-1:k1", "fp1");
        assertThat(adapter.acquire("CUST-1:LOAN-RS-IDEM-1:k1", "fp1").replay()).isFalse();
    }

    @Test
    void jpaPathShouldExecuteAtomicInsertSelectCompleteReclaimAndRelease() throws Exception {
        EntityManager em = mock(EntityManager.class);
        Query insertQuery = mock(Query.class);
        Query selectQuery = mock(Query.class);
        Query updateQuery = mock(Query.class);
        Query deleteQuery = mock(Query.class);

        when(em.createNativeQuery(Mockito.contains("INSERT INTO"))).thenReturn(insertQuery);
        when(em.createNativeQuery(Mockito.contains("SELECT fingerprint"))).thenReturn(selectQuery);
        when(em.createNativeQuery(Mockito.contains("UPDATE loan_service.loan_restructuring_idempotency")))
            .thenReturn(updateQuery);
        when(em.createNativeQuery(Mockito.contains("DELETE FROM"))).thenReturn(deleteQuery);

        for (Query q : List.of(insertQuery, selectQuery, updateQuery, deleteQuery)) {
            when(q.setParameter(anyInt(), any())).thenReturn(q);
        }

        JpaLoanRestructuringIdempotencyAdapter adapter = new JpaLoanRestructuringIdempotencyAdapter(em);
        LoanResponse sample = sampleResponse("LOAN-RS-JPA-1");
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(sample);

        when(insertQuery.executeUpdate()).thenReturn(1);
        assertThat(adapter.acquire("CUST-1:LOAN-1:k", "fp-1").replay()).isFalse();

        adapter.complete("CUST-1:LOAN-1:k", "fp-1", sample);
        verify(updateQuery).executeUpdate();

        when(insertQuery.executeUpdate()).thenReturn(0);
        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-1", "COMPLETED", json, Timestamp.from(Instant.now().plusSeconds(3600))}
        ));
        LoanRestructuringIdempotencyStore.Reservation replay = adapter.acquire("CUST-1:LOAN-1:k", "fp-1");
        assertThat(replay.replay()).isTrue();
        assertThat(replay.response().status()).isEqualTo("RESTRUCTURED");

        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-1", "COMPLETED", json, OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(10)}
        ));
        assertThat(adapter.acquire("CUST-1:LOAN-1:k", "fp-2").replay()).isFalse();

        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-2", "IN_PROGRESS", null, LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10)}
        ));
        assertThatThrownBy(() -> adapter.acquire("CUST-1:LOAN-1:k", "fp-2"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("in progress");

        adapter.release("CUST-1:LOAN-1:k", "fp-2");
        verify(deleteQuery).executeUpdate();
    }

    @Test
    void flywayMigrationShouldAllowRestructuredStatusRateBoundsAuditTrailAndIdempotencyTable() throws IOException {
        Path migration = locateMigration();
        String sql = Files.readString(migration);

        assertThat(sql).contains("chk_loan_status");
        assertThat(sql).contains("'RESTRUCTURED'");
        assertThat(sql).contains("'FULLY_PAID'");
        assertThat(sql).contains("chk_interest_rate");
        assertThat(sql).contains("100.0000");
        assertThat(sql).contains("restructured_base_principal");
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS loan_service.loan_restructurings");
        assertThat(sql).contains("approved_by");
        assertThat(sql).contains("reason");
        assertThat(sql).contains("previous_term");
        assertThat(sql).contains("new_term");
        assertThat(sql).contains("previous_rate");
        assertThat(sql).contains("new_rate");
        assertThat(sql).contains("restructured_principal");
        assertThat(sql).contains("restructure_date");
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS loan_service.loan_restructuring_idempotency");
    }

    private static Path locateMigration() throws IOException {
        String rel = "src/main/resources/db/migration/loan/V4__Add_loan_restructuring_and_idempotency.sql";
        for (Path candidate : List.of(Path.of(rel), Path.of("..", rel), Path.of("../..", rel), Path.of("../../..", rel))) {
            if (Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new IOException("Unable to locate " + rel);
    }

    private static LoanResponse sampleResponse(String loanId) {
        LocalDate today = LocalDate.of(2026, 12, 17);
        return new LoanResponse(
            loanId,
            "CUST-1",
            new BigDecimal("12000.00"),
            new BigDecimal("6.5000"),
            24,
            "RESTRUCTURED",
            today,
            today,
            today,
            today.plusMonths(24),
            new BigDecimal("10000.00"),
            new BigDecimal("445.46"),
            Instant.parse("2026-12-17T08:00:00Z"),
            Instant.parse("2026-12-17T09:00:00Z")
        );
    }
}
