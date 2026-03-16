package com.bank.compliance.infrastructure.persistence;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "compliance_results")
public class ComplianceResultJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "result_id", nullable = false, unique = true, length = 64)
    private String resultId;

    @Column(name = "transaction_id", nullable = false, unique = true, length = 128)
    private String transactionId;

    @Column(name = "customer_id", nullable = false, length = 128)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 16)
    private ComplianceDecision decision;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "compliance_result_reasons",
            joinColumns = @JoinColumn(name = "compliance_result_fk")
    )
    @Column(name = "reason", nullable = false, length = 255)
    private List<String> reasons = new ArrayList<>();

    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt;

    protected ComplianceResultJpaEntity() {
    }

    public static ComplianceResultJpaEntity fromDomain(ComplianceResult result) {
        ComplianceResultJpaEntity entity = new ComplianceResultJpaEntity();
        entity.resultId = result.getId().getValue();
        entity.transactionId = result.getTransactionId();
        entity.customerId = result.getCustomerId();
        entity.decision = result.getDecision();
        entity.reasons = new ArrayList<>(result.getReasons());
        entity.checkedAt = result.getCheckedAt();
        return entity;
    }

    public ComplianceResult toDomain() {
        return ComplianceResult.reconstitute(
                resultId,
                transactionId,
                customerId,
                decision,
                List.copyOf(reasons),
                checkedAt
        );
    }

    public Long getId() {
        return id;
    }

    public String getResultId() {
        return resultId;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public ComplianceDecision getDecision() {
        return decision;
    }

    public List<String> getReasons() {
        return List.copyOf(reasons);
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }
}
