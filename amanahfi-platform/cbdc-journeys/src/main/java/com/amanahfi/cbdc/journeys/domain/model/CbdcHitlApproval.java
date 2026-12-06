package com.amanahfi.cbdc.journeys.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

public class CbdcHitlApproval {

    public enum Status {
        PENDING,
        APPROVED,
        REJECTED,
        TIMED_OUT_DENIED
    }

    private final String challengeId;
    private final CbdcJourneyCode journeyCode;
    private final String mandateId;
    private final String actionFingerprint;
    private Status status;
    private final String initiatorAgentId;
    private String approverId;
    private String decisionNote;
    private boolean consumed;
    private final Instant expiresAt;
    private Long version;

    public CbdcHitlApproval(
            String challengeId,
            CbdcJourneyCode journeyCode,
            String mandateId,
            String actionFingerprint,
            Status status,
            String initiatorAgentId,
            String approverId,
            String decisionNote,
            boolean consumed,
            Instant expiresAt,
            Long version
    ) {
        this.challengeId = challengeId;
        this.journeyCode = journeyCode;
        this.mandateId = mandateId;
        this.actionFingerprint = actionFingerprint;
        this.status = status;
        this.initiatorAgentId = initiatorAgentId;
        this.approverId = approverId;
        this.decisionNote = decisionNote;
        this.consumed = consumed;
        this.expiresAt = expiresAt;
        this.version = version;
    }

    public static String fingerprint(
            CbdcJourneyCode journeyCode,
            String mandateId,
            String walletId,
            String targetId,
            String amountMinor,
            String currency
    ) {
        return fingerprint(journeyCode, mandateId, walletId, targetId, amountMinor, currency, "");
    }

    public static String fingerprint(
            CbdcJourneyCode journeyCode,
            String mandateId,
            String walletId,
            String targetId,
            String amountMinor,
            String currency,
            String bindingQualifier
    ) {
        return CbdcTraceparentSupport.sha256Hex(
                journeyCode.wireCode() + "|" + mandateId + "|" + walletId + "|" + targetId + "|"
                        + amountMinor + "|" + currency + "|" + (bindingQualifier == null ? "" : bindingQualifier)
        );
    }

    public void resolve(String approverId, boolean approve, String note, Instant now) {
        if (!now.isBefore(expiresAt)) {
            this.status = Status.TIMED_OUT_DENIED;
            throw new CbdcJourneyDeniedException(422, "hitl_timed_out",
                    "HITL approval timed out (fail-closed default deny)");
        }
        if (this.status != Status.PENDING) {
            throw new CbdcJourneyDeniedException(409, "hitl_already_resolved",
                    "HITL challenge already resolved with status " + this.status);
        }
        if (approverId == null || approverId.isBlank() || approverId.trim().equalsIgnoreCase(initiatorAgentId)) {
            throw new CbdcJourneyDeniedException(403, "dual_control_violation",
                    "Dual-control HITL approver must differ from initiatorAgentId");
        }
        this.approverId = approverId.trim();
        this.decisionNote = note;
        this.status = approve ? Status.APPROVED : Status.REJECTED;
    }

    public void consumeForExecution(String expectedMandateId, String expectedFingerprint, Instant now) {
        if (!now.isBefore(expiresAt)) {
            this.status = Status.TIMED_OUT_DENIED;
            throw new CbdcJourneyDeniedException(422, "hitl_timed_out",
                    "HITL approval expired prior to execution");
        }
        if (this.status != Status.APPROVED) {
            throw new CbdcJourneyDeniedException(422, "hitl_not_approved",
                    "HITL challenge is not approved: " + this.status);
        }
        if (this.consumed) {
            throw new CbdcJourneyDeniedException(409, "hitl_already_consumed",
                    "Single-use HITL approval has already been consumed");
        }
        if (!this.mandateId.equals(expectedMandateId)
                || !MessageDigest.isEqual(
                        this.actionFingerprint.getBytes(StandardCharsets.US_ASCII),
                        expectedFingerprint.getBytes(StandardCharsets.US_ASCII))) {
            throw new CbdcJourneyDeniedException(403, "hitl_parameter_binding_mismatch",
                    "HITL approval parameters do not match execution payload");
        }
        this.consumed = true;
    }

    public String getChallengeId() { return challengeId; }
    public CbdcJourneyCode getJourneyCode() { return journeyCode; }
    public String getMandateId() { return mandateId; }
    public String getActionFingerprint() { return actionFingerprint; }
    public Status getStatus() { return status; }
    public String getInitiatorAgentId() { return initiatorAgentId; }
    public String getApproverId() { return approverId; }
    public String getDecisionNote() { return decisionNote; }
    public boolean isConsumed() { return consumed; }
    public Instant getExpiresAt() { return expiresAt; }
    public Long getVersion() { return version; }
}
