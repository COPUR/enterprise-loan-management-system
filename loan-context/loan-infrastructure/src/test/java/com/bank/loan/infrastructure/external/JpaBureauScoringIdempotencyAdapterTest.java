package com.bank.loan.infrastructure.external;

import com.bank.loan.application.BureauScoringIdempotencyStore;
import com.bank.loan.application.dto.BureauScoreResponse;
import com.bank.loan.domain.BureauProvider;
import com.bank.loan.domain.BureauRiskTier;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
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

class JpaBureauScoringIdempotencyAdapterTest {

    @Test
    void fallbackStoreShouldBeAtomicAndSupportRollbackReleaseWhenEntityManagerAbsent() {
        JpaBureauScoringIdempotencyAdapter adapter = new JpaBureauScoringIdempotencyAdapter();
        BureauScoreResponse sample = sampleResponse("LOAN-BUREAU-1");

        assertThat(adapter.acquire("CUST-1:LOAN-BUREAU-1:k1", "fp1").replay()).isFalse();
        assertThatThrownBy(() -> adapter.acquire("CUST-1:LOAN-BUREAU-1:k1", "fp1"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("in progress");

        adapter.complete("CUST-1:LOAN-BUREAU-1:k1", "fp1", sample);
        BureauScoringIdempotencyStore.Reservation replay = adapter.acquire("CUST-1:LOAN-BUREAU-1:k1", "fp1");
        assertThat(replay.replay()).isTrue();
        assertThat(replay.response().loanId()).isEqualTo("LOAN-BUREAU-1");

        assertThatThrownBy(() -> adapter.acquire("CUST-1:LOAN-BUREAU-1:k1", "fp2"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("different bureau scoring");

        adapter.releaseRolledBack("CUST-1:LOAN-BUREAU-1:k1", "fp1");
        assertThat(adapter.acquire("CUST-1:LOAN-BUREAU-1:k1", "fp1").replay()).isFalse();
        adapter.release("CUST-1:LOAN-BUREAU-1:k1", "fp1");
        assertThat(adapter.acquire("CUST-1:LOAN-BUREAU-1:k1", "fp1").replay()).isFalse();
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
        when(em.createNativeQuery(Mockito.contains("UPDATE loan_service.bureau_scoring_idempotency"))).thenReturn(updateQuery);
        when(em.createNativeQuery(Mockito.contains("DELETE FROM"))).thenReturn(deleteQuery);

        for (Query q : List.of(insertQuery, selectQuery, updateQuery, deleteQuery)) {
            when(q.setParameter(anyInt(), any())).thenReturn(q);
        }

        JpaBureauScoringIdempotencyAdapter adapter = new JpaBureauScoringIdempotencyAdapter(em);
        BureauScoreResponse sample = sampleResponse("LOAN-BUREAU-JPA-1");
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(sample);

        when(insertQuery.executeUpdate()).thenReturn(1);
        assertThat(adapter.acquire("CUST-1:LOAN-1:k", "fp-1").replay()).isFalse();

        adapter.complete("CUST-1:LOAN-1:k", "fp-1", sample);
        verify(updateQuery).executeUpdate();

        when(insertQuery.executeUpdate()).thenReturn(0);
        when(selectQuery.getResultList()).thenReturn(List.<Object[]>of(
            new Object[]{"fp-1", "COMPLETED", json, Timestamp.from(Instant.now().plusSeconds(3600))}
        ));
        BureauScoringIdempotencyStore.Reservation replay = adapter.acquire("CUST-1:LOAN-1:k", "fp-1");
        assertThat(replay.replay()).isTrue();
        assertThat(replay.response().score()).isEqualTo(1620);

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
    void flywayMigrationShouldDefineBureauAssessmentColumnsAuditAndIdempotencyTable() throws IOException {
        Path migration = locateMigration();
        String sql = Files.readString(migration);

        assertThat(sql).contains("ALTER TABLE loan_service.loans");
        assertThat(sql).contains("bureau_provider");
        assertThat(sql).contains("consent_reference");
        assertThat(sql).contains("bureau_score");
        assertThat(sql).contains("bureau_risk_tier");
        assertThat(sql).contains("scored_at");
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS loan_service.loan_bureau_assessments");
        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS loan_service.bureau_scoring_idempotency");
    }

    private static Path locateMigration() throws IOException {
        List<Path> candidates = List.of(
            Path.of("src/main/resources/db/migration/loan/V3__Add_bureau_scoring_and_idempotency.sql"),
            Path.of("../src/main/resources/db/migration/loan/V3__Add_bureau_scoring_and_idempotency.sql"),
            Path.of("../../src/main/resources/db/migration/loan/V3__Add_bureau_scoring_and_idempotency.sql")
        );
        for (Path p : candidates) {
            if (Files.exists(p)) {
                return p;
            }
        }
        throw new IOException("Unable to locate V3__Add_bureau_scoring_and_idempotency.sql");
    }

    private static BureauScoreResponse sampleResponse(String loanId) {
        return new BureauScoreResponse(
            loanId,
            "CUST-1",
            BureauProvider.FINDEKS.name(),
            "CONSENT-1",
            1620,
            BureauRiskTier.EXCELLENT.name(),
            Instant.parse("2026-12-17T08:05:00Z")
        );
    }
}
