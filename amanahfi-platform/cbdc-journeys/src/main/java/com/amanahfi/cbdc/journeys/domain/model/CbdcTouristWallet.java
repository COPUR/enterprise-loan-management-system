package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Objects;

/**
 * Non-resident / tourist Digital Dirham wallet with Passport KYC identity hash and exit lifecycle (CB-13).
 */
public class CbdcTouristWallet {

    public enum Status {
        ACTIVE,
        EXITED
    }

    private final String walletId;
    private final String ownerSubject;
    private final String lfiCode;
    private final String passportCountry;
    private final String passportHash;
    private final CbdcWalletTier tier;
    private final String currency;
    private final String linkedDepositId;
    private final Instant exitExpiresAt;
    private Status status;
    private BigInteger defundedMinor;
    private String exitBorderPort;
    private String redemptionAccountRef;
    private final String auditId;
    private final String eventId;
    private final String traceparent;
    private final Instant createdAt;
    private Instant updatedAt;
    private final Long version;

    public CbdcTouristWallet(
            String walletId,
            String ownerSubject,
            String lfiCode,
            String passportCountry,
            String passportHash,
            CbdcWalletTier tier,
            String currency,
            String linkedDepositId,
            Instant exitExpiresAt,
            Status status,
            BigInteger defundedMinor,
            String exitBorderPort,
            String redemptionAccountRef,
            String auditId,
            String eventId,
            String traceparent,
            Instant createdAt,
            Instant updatedAt,
            Long version
    ) {
        this.walletId = requireText(walletId, "walletId");
        this.ownerSubject = requireText(ownerSubject, "ownerSubject");
        this.lfiCode = requireText(lfiCode, "lfiCode");
        this.passportCountry = normalizeCountry(passportCountry);
        this.passportHash = requireText(passportHash, "passportHash");
        this.tier = Objects.requireNonNull(tier, "tier is required");
        this.currency = normalizeCurrency(currency);
        this.linkedDepositId = linkedDepositId == null || linkedDepositId.isBlank() ? null : linkedDepositId.trim();
        this.exitExpiresAt = Objects.requireNonNull(exitExpiresAt, "exitExpiresAt is required");
        this.status = Objects.requireNonNull(status, "status is required");
        this.defundedMinor = Objects.requireNonNull(defundedMinor, "defundedMinor is required");
        this.exitBorderPort = exitBorderPort;
        this.redemptionAccountRef = redemptionAccountRef;
        this.auditId = requireText(auditId, "auditId");
        this.eventId = requireText(eventId, "eventId");
        this.traceparent = requireText(traceparent, "traceparent");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt is required");
        this.version = version;
    }

    public static CbdcTouristWallet onboard(
            String walletId,
            String ownerSubject,
            String lfiCode,
            String passportCountry,
            String passportNumber,
            String currency,
            Instant exitExpiresAt,
            Instant now
    ) {
        return onboard(walletId, ownerSubject, lfiCode, passportCountry, passportNumber, currency,
                null, exitExpiresAt, "aud-pending", "evt-pending", "00-11111111111111111111111111111111-1111111111111111-01", now);
    }

    public static CbdcTouristWallet onboard(
            String walletId,
            String ownerSubject,
            String lfiCode,
            String passportCountry,
            String passportNumber,
            String currency,
            String linkedDepositId,
            Instant exitExpiresAt,
            String auditId,
            String eventId,
            String traceparent,
            Instant now
    ) {
        String normCountry = normalizeCountry(passportCountry);
        String passportHash = hashPassport(normCountry, passportNumber);
        if (exitExpiresAt == null || !exitExpiresAt.isAfter(Objects.requireNonNull(now, "now is required"))) {
            throw new CbdcJourneyException(400, "invalid_request", "exitExpiresAt must be in the future");
        }
        return new CbdcTouristWallet(
                walletId,
                ownerSubject,
                lfiCode,
                normCountry,
                passportHash,
                CbdcWalletTier.TIER_1,
                currency,
                linkedDepositId,
                exitExpiresAt,
                Status.ACTIVE,
                BigInteger.ZERO,
                null,
                null,
                auditId,
                eventId,
                traceparent,
                now,
                now,
                null
        );
    }

    public void assertUsable(Instant now) {
        if (this.status == Status.EXITED) {
            throw new CbdcJourneyDeniedException(422, "tourist_wallet_exited",
                    "Tourist wallet has exited and been defunded: " + walletId);
        }
        if (now != null && now.isAfter(this.exitExpiresAt)) {
            throw new CbdcJourneyDeniedException(422, "tourist_wallet_expired",
                    "Tourist wallet passport validity expired at " + this.exitExpiresAt);
        }
    }

    public BigInteger markExited(BigInteger defundMinor, String borderPort, String redemptionRef, Instant now) {
        if (this.status == Status.EXITED) {
            return this.defundedMinor;
        }
        BigInteger amount = defundMinor == null ? BigInteger.ZERO : defundMinor;
        if (amount.compareTo(BigInteger.ZERO) < 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "defundMinor cannot be negative");
        }
        this.status = Status.EXITED;
        this.defundedMinor = amount;
        this.exitBorderPort = borderPort == null || borderPort.isBlank() ? "UAE-BORDER-EXIT" : borderPort.trim();
        this.redemptionAccountRef = redemptionRef == null || redemptionRef.isBlank()
                ? "EXT-TOUR-SETTLE-" + walletId
                : redemptionRef.trim();
        this.updatedAt = Objects.requireNonNull(now, "now is required");
        return this.defundedMinor;
    }

    public static String normalizeCountry(String country) {
        String norm = requireText(country, "passportCountry").toUpperCase();
        if (!norm.matches("^[A-Z]{2,3}$")) {
            throw new CbdcJourneyException(400, "invalid_request", "passportCountry must be ISO-2/3 code");
        }
        return norm;
    }

    public static String hashPassport(String passportCountry, String passportNumber) {
        String normCountry = normalizeCountry(passportCountry);
        String normPassport = requireText(passportNumber, "passportNumber");
        return CbdcTraceparentSupport.sha256Hex(normCountry + ":" + normPassport.toUpperCase());
    }

    private static String normalizeCurrency(String curr) {
        String norm = requireText(curr, "currency").toUpperCase();
        if (!norm.matches("^[A-Z]{3}$")) {
            throw new CbdcJourneyException(400, "invalid_request", "currency must be 3-letter ISO code");
        }
        return norm;
    }

    private static String requireText(String val, String field) {
        if (val == null || val.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", field + " is required");
        }
        return val.trim();
    }

    public String getWalletId() { return walletId; }
    public String getOwnerSubject() { return ownerSubject; }
    public String getLfiCode() { return lfiCode; }
    public String getPassportCountry() { return passportCountry; }
    public String getPassportHash() { return passportHash; }
    public CbdcWalletTier getTier() { return tier; }
    public String getCurrency() { return currency; }
    public String getLinkedDepositId() { return linkedDepositId; }
    public Instant getExitExpiresAt() { return exitExpiresAt; }
    public Status getStatus() { return status; }
    public BigInteger getDefundedMinor() { return defundedMinor; }
    public String getExitBorderPort() { return exitBorderPort; }
    public String getRedemptionAccountRef() { return redemptionAccountRef; }
    public String getAuditId() { return auditId; }
    public String getEventId() { return eventId; }
    public String getTraceparent() { return traceparent; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
