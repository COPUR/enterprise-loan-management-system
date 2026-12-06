package com.amanahfi.cbdc.journeys.domain.model;

import java.time.Instant;
import java.util.Objects;

public class CbdcKycRecord {

    public enum Status {
        PASSED,
        FAILED
    }

    private final String subject;
    private Status status;
    private String verifiedBy;
    private String verificationRef;
    private Instant updatedAt;
    private Long version;

    public CbdcKycRecord(
            String subject,
            Status status,
            String verifiedBy,
            String verificationRef,
            Instant updatedAt,
            Long version
    ) {
        if (subject == null || subject.isBlank()) {
            throw new IllegalArgumentException("KYC subject is required");
        }
        this.subject = subject.trim();
        this.status = Objects.requireNonNull(status, "KYC status is required");
        if (verifiedBy == null || verifiedBy.isBlank()) {
            throw new IllegalArgumentException("KYC verifiedBy is required");
        }
        this.verifiedBy = verifiedBy.trim();
        if (verificationRef == null || verificationRef.isBlank()) {
            throw new IllegalArgumentException("KYC verificationRef is required");
        }
        this.verificationRef = verificationRef.trim();
        this.updatedAt = Objects.requireNonNull(updatedAt, "KYC updatedAt is required");
        this.version = version;
    }

    public void updateVerification(Status status, String verifiedBy, String verificationRef, Instant now) {
        this.status = Objects.requireNonNull(status, "KYC status is required");
        if (verifiedBy == null || verifiedBy.isBlank()) {
            throw new IllegalArgumentException("KYC verifiedBy is required");
        }
        this.verifiedBy = verifiedBy.trim();
        if (verificationRef == null || verificationRef.isBlank()) {
            throw new IllegalArgumentException("KYC verificationRef is required");
        }
        this.verificationRef = verificationRef.trim();
        this.updatedAt = Objects.requireNonNull(now, "KYC updatedAt is required");
    }

    public String getSubject() {
        return subject;
    }

    public Status getStatus() {
        return status;
    }

    public String getVerifiedBy() {
        return verifiedBy;
    }

    public String getVerificationRef() {
        return verificationRef;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
