package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "cbdc_kyc_records")
public class CbdcKycRecordEntity {

    @Id
    @Column(name = "subject", length = 128)
    private String subject;

    @Enumerated(EnumType.STRING)
    @Column(name = "kyc_status", nullable = false, length = 16)
    private CbdcKycRecord.Status status;

    @Column(name = "verified_by", nullable = false, length = 128)
    private String verifiedBy;

    @Column(name = "verification_ref", nullable = false, length = 128)
    private String verificationRef;

    @Column(name = "passport_country", length = 3)
    private String passportCountry;

    @Column(name = "passport_hash", length = 64)
    private String passportHash;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected CbdcKycRecordEntity() {
    }

    public static CbdcKycRecordEntity fromDomain(CbdcKycRecord record) {
        CbdcKycRecordEntity entity = new CbdcKycRecordEntity();
        entity.subject = record.getSubject();
        entity.status = record.getStatus();
        entity.verifiedBy = record.getVerifiedBy();
        entity.verificationRef = record.getVerificationRef();
        entity.passportCountry = record.getPassportCountry();
        entity.passportHash = record.getPassportHash();
        entity.updatedAt = record.getUpdatedAt();
        entity.version = record.getVersion();
        return entity;
    }

    public CbdcKycRecord toDomain() {
        return new CbdcKycRecord(
                subject, status, verifiedBy, verificationRef, passportCountry, passportHash, updatedAt, version
        );
    }
}
