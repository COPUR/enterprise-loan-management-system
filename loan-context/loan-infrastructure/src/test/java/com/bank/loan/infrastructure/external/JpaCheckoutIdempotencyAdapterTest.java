package com.bank.loan.infrastructure.external;

import com.bank.loan.application.CheckoutIdempotencyStore;
import com.bank.loan.application.dto.LoanResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JpaCheckoutIdempotencyAdapterTest {

    @Test
    void fallbackStoreShouldBeAtomicAndBoundedWhenEntityManagerIsAbsent() {
        JpaCheckoutIdempotencyAdapter adapter = new JpaCheckoutIdempotencyAdapter();
        LoanResponse sample = sampleResponse("LOAN-ADAPT-1");

        assertThat(adapter.acquire("k1", "fp1").replay()).isFalse();
        assertThatThrownBy(() -> adapter.acquire("k1", "fp1"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("in progress");

        adapter.complete("k1", "fp1", sample);
        CheckoutIdempotencyStore.Reservation replay = adapter.acquire("k1", "fp1");
        assertThat(replay.replay()).isTrue();
        assertThat(replay.response().loanId()).isEqualTo("LOAN-ADAPT-1");

        assertThatThrownBy(() -> adapter.acquire("k1", "fp2"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("different checkout payload");

        assertThat(adapter.acquire("k2", "fp2").replay()).isFalse();
        adapter.release("k2", "fp2");
        assertThat(adapter.acquire("k2", "fp2").replay()).isFalse();
    }

    @Test
    void jpaPathShouldExecuteAtomicInsertSelectCompleteAndRelease() throws Exception {
        EntityManager em = mock(EntityManager.class);
        Query insertQuery = mock(Query.class);
        Query selectQuery = mock(Query.class);
        Query updateQuery = mock(Query.class);
        Query deleteQuery = mock(Query.class);

        when(em.createNativeQuery(Mockito.contains("INSERT INTO"))).thenReturn(insertQuery);
        when(em.createNativeQuery(Mockito.contains("SELECT fingerprint"))).thenReturn(selectQuery);
        when(em.createNativeQuery(Mockito.contains("UPDATE loan_service.checkout_loan_idempotency"))).thenReturn(updateQuery);
        when(em.createNativeQuery(Mockito.contains("DELETE FROM"))).thenReturn(deleteQuery);

        for (Query q : List.of(insertQuery, selectQuery, updateQuery, deleteQuery)) {
            when(q.setParameter(anyInt(), any())).thenReturn(q);
        }

        JpaCheckoutIdempotencyAdapter adapter = new JpaCheckoutIdempotencyAdapter(em);
        LoanResponse sample = sampleResponse("LOAN-JPA-1");
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(sample);

        // Fresh insert succeeds
        when(insertQuery.executeUpdate()).thenReturn(1);
        assertThat(adapter.acquire("k-jpa", "fp-1").replay()).isFalse();

        adapter.complete("k-jpa", "fp-1", sample);
        verify(updateQuery).executeUpdate();

        // Existing completed row returns replay
        when(insertQuery.executeUpdate()).thenReturn(0);
        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-1", "COMPLETED", json, Timestamp.from(Instant.now().plusSeconds(3600))}
        ));
        CheckoutIdempotencyStore.Reservation replay = adapter.acquire("k-jpa", "fp-1");
        assertThat(replay.replay()).isTrue();
        assertThat(replay.response().loanId()).isEqualTo("LOAN-JPA-1");

        // Conflicting fingerprint throws
        assertThatThrownBy(() -> adapter.acquire("k-jpa", "fp-other"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("different checkout payload");

        // In-progress row throws
        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-1", "IN_PROGRESS", null, Timestamp.from(Instant.now().plusSeconds(3600))}
        ));
        assertThatThrownBy(() -> adapter.acquire("k-jpa", "fp-1"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("in progress");

        // Expired row is reclaimed (supports Instant / OffsetDateTime / LocalDateTime too)
        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-old", "COMPLETED", json, Instant.now().minusSeconds(60)}
        ));
        assertThat(adapter.acquire("k-jpa", "fp-new").replay()).isFalse();

        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-old2", "COMPLETED", json, OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(60)}
        ));
        assertThat(adapter.acquire("k-jpa", "fp-new2").replay()).isFalse();

        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-old3", "COMPLETED", json, LocalDateTime.now(ZoneOffset.UTC).minusSeconds(60)}
        ));
        assertThat(adapter.acquire("k-jpa", "fp-new3").replay()).isFalse();

        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-bad", "COMPLETED", json, "not-a-timestamp"}
        ));
        assertThatThrownBy(() -> adapter.acquire("k-jpa", "fp-bad"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Unexpected expires_at");

        adapter.release("k-jpa", "fp-new");
        verify(deleteQuery).executeUpdate();
    }

    private static LoanResponse sampleResponse(String loanId) {
        return new LoanResponse(
            loanId,
            "CUST-1",
            new BigDecimal("5000.00"),
            new BigDecimal("9.5000"),
            24,
            "CREATED",
            LocalDate.of(2026, 12, 15),
            null,
            null,
            null,
            new BigDecimal("5000.00"),
            new BigDecimal("229.58"),
            Instant.parse("2026-12-15T01:00:00Z"),
            Instant.parse("2026-12-15T01:00:00Z")
        );
    }
}
