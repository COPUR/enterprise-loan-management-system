package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(name = "cbdc_tourist_wallets")
public class CbdcTouristWalletEntity {

    @Id
    @Column(name = "wallet_id", length = 128)
    private String walletId;

    @Column(name = "owner_subject", nullable = false, length = 128)
    private String ownerSubject;

    @Column(name = "lfi_code", nullable = false, length = 32)
    private String lfiCode;

    @Column(name = "passport_country", nullable = false, length = 3)
    private String passportCountry;

    @Column(name = "passport_hash", nullable = false, length = 64)
    private String passportHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier", nullable = false, length = 16)
    private CbdcWalletTier tier;

    @Column(name = "residency_status", nullable = false, length = 32)
    private String residencyStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private CbdcTouristWallet.Status status;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "linked_deposit_id", length = 128)
    private String linkedDepositId;

    @Column(name = "exit_expires_at", nullable = false)
    private Instant exitExpiresAt;

    @Column(name = "defunded_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger defundedMinor;

    @Column(name = "exit_border_port", length = 64)
    private String exitBorderPort;

    @Column(name = "redemption_account_ref", length = 128)
    private String redemptionAccountRef;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static CbdcTouristWalletEntity fromDomain(CbdcTouristWallet d) {
        CbdcTouristWalletEntity e = new CbdcTouristWalletEntity();
        e.walletId = d.getWalletId();
        e.ownerSubject = d.getOwnerSubject();
        e.lfiCode = d.getLfiCode();
        e.passportCountry = d.getPassportCountry();
        e.passportHash = d.getPassportHash();
        e.tier = d.getTier();
        e.residencyStatus = "NON_RESIDENT_TOURIST";
        e.status = d.getStatus();
        e.currency = d.getCurrency();
        e.linkedDepositId = d.getLinkedDepositId();
        e.exitExpiresAt = d.getExitExpiresAt();
        e.defundedMinor = d.getDefundedMinor();
        e.exitBorderPort = d.getExitBorderPort();
        e.redemptionAccountRef = d.getRedemptionAccountRef();
        e.auditId = d.getAuditId();
        e.eventId = d.getEventId();
        e.traceparent = d.getTraceparent();
        e.createdAt = d.getCreatedAt();
        e.updatedAt = d.getUpdatedAt();
        e.version = d.getVersion();
        return e;
    }

    public CbdcTouristWallet toDomain() {
        return new CbdcTouristWallet(
                walletId,
                ownerSubject,
                lfiCode,
                passportCountry,
                passportHash,
                tier,
                currency,
                linkedDepositId,
                exitExpiresAt,
                status,
                defundedMinor,
                exitBorderPort,
                redemptionAccountRef,
                auditId,
                eventId,
                traceparent,
                createdAt,
                updatedAt,
                version
        );
    }
}
