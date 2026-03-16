package com.bank.risk.infrastructure.persistence;

import com.bank.risk.domain.RiskAssessment;
import com.bank.risk.domain.RiskDecision;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "risk_assessments")
public class RiskAssessmentJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long pk;

    @Column(name = "assessment_id", nullable = false, unique = true)
    private String assessmentId;

    @Column(name = "transaction_id", nullable = false, unique = true)
    private String transactionId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "score", nullable = false)
    private int score;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false)
    private RiskDecision decision;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "risk_assessment_reasons", joinColumns = @JoinColumn(name = "risk_assessment_pk"))
    @Column(name = "reason", nullable = false)
    private List<String> reasons = new ArrayList<>();

    @Column(name = "assessed_at", nullable = false)
    private Instant assessedAt;

    protected RiskAssessmentJpaEntity() {
    }

    public static RiskAssessmentJpaEntity fromDomain(RiskAssessment assessment) {
        RiskAssessmentJpaEntity entity = new RiskAssessmentJpaEntity();
        entity.assessmentId = assessment.getId().getValue();
        entity.transactionId = assessment.getTransactionId();
        entity.amount = assessment.getAmount();
        entity.currency = assessment.getCurrency();
        entity.score = assessment.getScore();
        entity.decision = assessment.getDecision();
        entity.reasons = new ArrayList<>(assessment.getReasons());
        entity.assessedAt = assessment.getAssessedAt();
        return entity;
    }

    public RiskAssessment toDomain() {
        return RiskAssessment.reconstitute(
                assessmentId,
                transactionId,
                amount,
                currency,
                score,
                decision,
                List.copyOf(reasons),
                assessedAt
        );
    }

    public Long getPk() {
        return pk;
    }

    public String getAssessmentId() {
        return assessmentId;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public int getScore() {
        return score;
    }

    public RiskDecision getDecision() {
        return decision;
    }

    public List<String> getReasons() {
        return List.copyOf(reasons);
    }

    public Instant getAssessedAt() {
        return assessedAt;
    }
}
