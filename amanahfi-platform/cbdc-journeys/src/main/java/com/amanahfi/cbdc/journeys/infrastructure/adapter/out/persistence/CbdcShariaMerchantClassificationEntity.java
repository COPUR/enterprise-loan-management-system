package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaMerchantClassification;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "cbdc_sharia_merchant_classifications")
public class CbdcShariaMerchantClassificationEntity {

    @Id
    @Column(name = "wallet_id", length = 128)
    private String walletId;

    @Column(name = "merchant_id", nullable = false, length = 64)
    private String merchantId;

    @Column(name = "mcc", nullable = false, length = 16)
    private String mcc;

    @Column(name = "purpose_code", nullable = false, length = 64)
    private String purposeCode;

    @Column(name = "acquirer_ref", nullable = false, length = 128)
    private String acquirerRef;

    @Column(name = "attested_by", nullable = false, length = 128)
    private String attestedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static CbdcShariaMerchantClassificationEntity fromDomain(CbdcShariaMerchantClassification c) {
        CbdcShariaMerchantClassificationEntity e = new CbdcShariaMerchantClassificationEntity();
        e.walletId = c.walletId();
        e.merchantId = c.merchantId();
        e.mcc = c.mcc();
        e.purposeCode = c.purposeCode();
        e.acquirerRef = c.acquirerRef();
        e.attestedBy = c.attestedBy();
        e.updatedAt = c.updatedAt();
        return e;
    }

    public CbdcShariaMerchantClassification toDomain() {
        return new CbdcShariaMerchantClassification(
                walletId,
                merchantId,
                mcc,
                purposeCode,
                acquirerRef,
                attestedBy,
                updatedAt
        );
    }
}
