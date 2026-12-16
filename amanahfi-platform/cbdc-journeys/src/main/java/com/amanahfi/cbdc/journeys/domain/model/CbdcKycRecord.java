package com.amanahfi.cbdc.journeys.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Locale;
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
    private String passportCountry;
    private String passportHash;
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
        this(subject, status, verifiedBy, verificationRef, null, null, updatedAt, version);
    }

    public CbdcKycRecord(
            String subject,
            Status status,
            String verifiedBy,
            String verificationRef,
            String passportCountry,
            String passportHash,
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
        this.passportCountry = normalizeOptionalCountry(passportCountry);
        this.passportHash = normalizeOptionalHash(passportHash);
        this.updatedAt = Objects.requireNonNull(updatedAt, "KYC updatedAt is required");
        this.version = version;
    }

    public void updateVerification(Status status, String verifiedBy, String verificationRef, Instant now) {
        updateVerification(status, verifiedBy, verificationRef, null, null, now);
    }

    public void updateVerification(
            Status status,
            String verifiedBy,
            String verificationRef,
            String passportCountry,
            String passportHash,
            Instant now
    ) {
        this.status = Objects.requireNonNull(status, "KYC status is required");
        if (verifiedBy == null || verifiedBy.isBlank()) {
            throw new IllegalArgumentException("KYC verifiedBy is required");
        }
        this.verifiedBy = verifiedBy.trim();
        if (verificationRef == null || verificationRef.isBlank()) {
            throw new IllegalArgumentException("KYC verificationRef is required");
        }
        this.verificationRef = verificationRef.trim();
        this.passportCountry = normalizeOptionalCountry(passportCountry);
        this.passportHash = normalizeOptionalHash(passportHash);
        this.updatedAt = Objects.requireNonNull(now, "KYC updatedAt is required");
    }

    public boolean matchesPassport(String country, String hash) {
        if (this.status != Status.PASSED || this.passportCountry == null || this.passportHash == null) {
            return false;
        }
        String normCountry = normalizeOptionalCountry(country);
        String normHash = normalizeOptionalHash(hash);
        if (normCountry == null || normHash == null) {
            return false;
        }
        return this.passportCountry.equals(normCountry)
                && MessageDigest.isEqual(
                        this.passportHash.getBytes(StandardCharsets.US_ASCII),
                        normHash.getBytes(StandardCharsets.US_ASCII)
                );
    }

    private static String normalizeOptionalCountry(String country) {
        if (country == null || country.isBlank()) {
            return null;
        }
        return country.trim().toUpperCase(Locale.ROOT);
    }

    private static String normalizeOptionalHash(String hash) {
        if (hash == null || hash.isBlank()) {
            return null;
        }
        return hash.trim().toLowerCase(Locale.ROOT);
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

    public String getPassportCountry() {
        return passportCountry;
    }

    public String getPassportHash() {
        return passportHash;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
