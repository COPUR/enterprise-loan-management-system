package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

@Entity
@Immutable
@Table(name = "cbdc_journey_audits")
public class CbdcAuditDecisionEntity {

    @Id
    @Column(name = "audit_id", length = 128)
    private String auditId;

    @Enumerated(EnumType.STRING)
    @Column(name = "journey_code", nullable = false, length = 32)
    private CbdcJourneyCode journeyCode;

    @Column(name = "decision", nullable = false, length = 32)
    private String decision;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "agent_id", nullable = false, length = 128)
    private String agentId;

    @Column(name = "mandate_id", length = 128)
    private String mandateId;

    @Column(name = "wallet_id", nullable = false, length = 128)
    private String walletId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected CbdcAuditDecisionEntity() {
    }

    public static CbdcAuditDecisionEntity fromDomain(CbdcAuditDecision d) {
        CbdcAuditDecisionEntity e = new CbdcAuditDecisionEntity();
        e.auditId = d.auditId();
        e.journeyCode = d.journeyCode();
        e.decision = d.decision();
        e.reason = d.reason();
        e.agentId = d.agentId();
        e.mandateId = d.mandateId();
        e.walletId = d.walletId();
        e.traceparent = d.traceparent();
        e.occurredAt = d.occurredAt();
        return e;
    }

    public CbdcAuditDecision toDomain() {
        return new CbdcAuditDecision(auditId, journeyCode, decision, reason, agentId, mandateId, walletId, traceparent, occurredAt);
    }
}
