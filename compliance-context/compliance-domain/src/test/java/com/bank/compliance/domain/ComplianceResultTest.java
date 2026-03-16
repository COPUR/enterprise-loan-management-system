package com.bank.compliance.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ComplianceResultTest {

    @Test
    void shouldCreateResultAndExposeFlags() {
        ComplianceResult result = ComplianceResult.create("TX-1", "C-1", ComplianceDecision.PASS, List.of("COMPLIANT"));

        assertThat(result.getId().getValue()).startsWith("CMP-");
        assertThat(result.getTransactionId()).isEqualTo("TX-1");
        assertThat(result.isPassed()).isTrue();
    }

    @Test
    void shouldRejectInvalidIdentifiers() {
        assertThatThrownBy(() -> ComplianceResult.create("", "C-1", ComplianceDecision.FAIL, List.of("x")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("transactionId");

        assertThatThrownBy(() -> ComplianceResult.create("TX", "", ComplianceDecision.FAIL, List.of("x")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("customerId");
    }

    @Test
    void shouldReconstituteSnapshotForPersistenceAdapters() {
        Instant checkedAt = Instant.parse("2026-03-16T09:10:11Z");

        ComplianceResult result = ComplianceResult.reconstitute(
                "CMP-123",
                "TX-RESTORE-1",
                "C-42",
                ComplianceDecision.REVIEW,
                List.of("PEP_MATCH"),
                checkedAt
        );

        assertThat(result.getId().getValue()).isEqualTo("CMP-123");
        assertThat(result.getTransactionId()).isEqualTo("TX-RESTORE-1");
        assertThat(result.getCustomerId()).isEqualTo("C-42");
        assertThat(result.getDecision()).isEqualTo(ComplianceDecision.REVIEW);
        assertThat(result.getReasons()).containsExactly("PEP_MATCH");
        assertThat(result.getCheckedAt()).isEqualTo(checkedAt);
    }
}
