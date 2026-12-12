package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrow;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_programmable_escrows",
        indexes = {
                @Index(name = "idx_cbdc_esc_source_time", columnList = "source_wallet_id,created_at")
        }
)
public class CbdcProgrammableEscrowEntity {

    @Id
    @Column(name = "escrow_id", length = 128)
    private String escrowId;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

    @Column(name = "beneficiary_wallet_id", nullable = false, length = 128)
    private String beneficiaryWalletId;

    @Column(name = "program_kind", nullable = false, length = 32)
    private String programKind;

    @Column(name = "condition_type", nullable = false, length = 128)
    private String conditionType;

    @Column(name = "allowed_merchant_category", length = 64)
    private String allowedMerchantCategory;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static CbdcProgrammableEscrowEntity fromDomain(CbdcProgrammableEscrow d) {
        CbdcProgrammableEscrowEntity e = new CbdcProgrammableEscrowEntity();
        e.escrowId = d.getEscrowId();
        e.sourceWalletId = d.getSourceWalletId();
        e.beneficiaryWalletId = d.getBeneficiaryWalletId();
        e.programKind = d.getProgramKind().name();
        e.conditionType = d.getConditionType();
        e.allowedMerchantCategory = d.getAllowedMerchantCategory();
        e.amountMinor = d.getAmountMinor();
        e.currency = d.getCurrency();
        e.status = d.getStatus().name();
        e.createdAt = d.getCreatedAt();
        e.expiresAt = d.getExpiresAt();
        e.settledAt = d.getSettledAt();
        e.version = d.getVersion();
        return e;
    }

    public CbdcProgrammableEscrow toDomain() {
        return new CbdcProgrammableEscrow(
                escrowId,
                sourceWalletId,
                beneficiaryWalletId,
                CbdcProgrammableEscrow.ProgramKind.valueOf(programKind),
                conditionType,
                allowedMerchantCategory,
                amountMinor,
                currency,
                CbdcProgrammableEscrow.Status.valueOf(status),
                createdAt,
                expiresAt,
                settledAt,
                version
        );
    }
}
