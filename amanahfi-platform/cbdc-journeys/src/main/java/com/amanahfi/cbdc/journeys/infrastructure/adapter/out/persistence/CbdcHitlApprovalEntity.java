package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "cbdc_hitl_approvals")
public class CbdcHitlApprovalEntity {

    @Id
    @Column(name = "challenge_id", length = 128)
    private String challengeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "journey_code", nullable = false, length = 32)
    private CbdcJourneyCode journeyCode;

    @Column(name = "mandate_id", nullable = false, length = 128)
    private String mandateId;

    @Column(name = "action_fingerprint", nullable = false, length = 64)
    private String actionFingerprint;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private CbdcHitlApproval.Status status;

    @Column(name = "initiator_agent_id", nullable = false, length = 128)
    private String initiatorAgentId;

    @Column(name = "approver_id", length = 128)
    private String approverId;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    @Column(name = "consumed", nullable = false)
    private boolean consumed;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Version
    private Long version;

    protected CbdcHitlApprovalEntity() {
    }

    public static CbdcHitlApprovalEntity fromDomain(CbdcHitlApproval a) {
        CbdcHitlApprovalEntity e = new CbdcHitlApprovalEntity();
        e.challengeId = a.getChallengeId();
        e.journeyCode = a.getJourneyCode();
        e.mandateId = a.getMandateId();
        e.actionFingerprint = a.getActionFingerprint();
        e.status = a.getStatus();
        e.initiatorAgentId = a.getInitiatorAgentId();
        e.approverId = a.getApproverId();
        e.decisionNote = a.getDecisionNote();
        e.consumed = a.isConsumed();
        e.expiresAt = a.getExpiresAt();
        e.version = a.getVersion();
        return e;
    }

    public CbdcHitlApproval toDomain() {
        return new CbdcHitlApproval(
                challengeId, journeyCode, mandateId, actionFingerprint, status,
                initiatorAgentId, approverId, decisionNote, consumed, expiresAt, version
        );
    }
}
