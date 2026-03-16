package com.bank.compliance.infrastructure.persistence;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JpaComplianceResultRepositoryTest {

    @Test
    void shouldPersistAndRestoreDomainModel() {
        JpaComplianceResultRepository.SpringDataComplianceResultRepository springDataRepository = mock(
                JpaComplianceResultRepository.SpringDataComplianceResultRepository.class
        );
        JpaComplianceResultRepository repository = new JpaComplianceResultRepository(springDataRepository);

        ComplianceResult input = ComplianceResult.reconstitute(
                "CMP-1",
                "TX-SAVE-1",
                "C-1",
                ComplianceDecision.PASS,
                List.of("COMPLIANT"),
                Instant.parse("2026-03-16T10:10:10Z")
        );

        ComplianceResultJpaEntity persisted = ComplianceResultJpaEntity.fromDomain(input);
        when(springDataRepository.save(any(ComplianceResultJpaEntity.class))).thenReturn(persisted);

        ComplianceResult saved = repository.save(input);

        verify(springDataRepository).save(any(ComplianceResultJpaEntity.class));
        assertThat(saved.getId().getValue()).isEqualTo("CMP-1");
        assertThat(saved.getTransactionId()).isEqualTo("TX-SAVE-1");
        assertThat(saved.getDecision()).isEqualTo(ComplianceDecision.PASS);
    }

    @Test
    void shouldFindByTransactionId() {
        JpaComplianceResultRepository.SpringDataComplianceResultRepository springDataRepository = mock(
                JpaComplianceResultRepository.SpringDataComplianceResultRepository.class
        );
        JpaComplianceResultRepository repository = new JpaComplianceResultRepository(springDataRepository);

        ComplianceResultJpaEntity entity = ComplianceResultJpaEntity.fromDomain(
                ComplianceResult.reconstitute(
                        "CMP-2",
                        "TX-FIND-1",
                        "C-2",
                        ComplianceDecision.REVIEW,
                        List.of("PEP_REVIEW"),
                        Instant.parse("2026-03-16T11:00:00Z")
                )
        );
        when(springDataRepository.findByTransactionId("TX-FIND-1")).thenReturn(Optional.of(entity));
        when(springDataRepository.findByTransactionId("UNKNOWN")).thenReturn(Optional.empty());

        assertThat(repository.findByTransactionId("TX-FIND-1"))
                .isPresent()
                .get()
                .extracting(ComplianceResult::getId)
                .extracting(id -> id.getValue())
                .isEqualTo("CMP-2");
        assertThat(repository.findByTransactionId("UNKNOWN")).isEmpty();
    }
}
