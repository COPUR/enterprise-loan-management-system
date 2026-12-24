package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvp;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import org.springframework.data.domain.Persistable;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_tokenised_asset_dvp",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_dvp_buyer_idem",
                        columnNames = {"buyer_wallet_id", "idempotency_key"}
                )
        },
        indexes = {
                @Index(name = "idx_cbdc_dvp_buyer_time", columnList = "buyer_wallet_id,occurred_at")
        }
)
public class CbdcTokenisedAssetDvpEntity implements Persistable<String> {

    @Transient
    private boolean newRecord = true;

    @Override
    public String getId() {
        return dvpOrderId;
    }

    @Override
    public boolean isNew() {
        return newRecord;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        newRecord = false;
    }

    @Id
    @Column(name = "dvp_order_id", length = 128)
    private String dvpOrderId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "buyer_wallet_id", nullable = false, length = 128)
    private String buyerWalletId;

    @Column(name = "seller_wallet_id", nullable = false, length = 128)
    private String sellerWalletId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "asset_registry_id", nullable = false, length = 64)
    private String assetRegistryId;

    @Column(name = "asset_id", nullable = false, length = 128)
    private String assetId;

    @Column(name = "asset_quantity_units", nullable = false, precision = 38, scale = 0)
    private BigInteger assetQuantityUnits;

    @Column(name = "cash_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger cashAmountMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "custody_tx_ref", nullable = false, length = 128)
    private String custodyTxRef;

    @Column(name = "dry_run", nullable = false)
    private boolean dryRun;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "req_hash", nullable = false, length = 64)
    private String reqHash;

    @Column(name = "response_json", columnDefinition = "TEXT")
    private String responseJson;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    public static CbdcTokenisedAssetDvpEntity fromDomain(CbdcTokenisedAssetDvp d) {
        CbdcTokenisedAssetDvpEntity e = new CbdcTokenisedAssetDvpEntity();
        e.dvpOrderId = d.dvpOrderId();
        e.executionId = d.executionId();
        e.buyerWalletId = d.buyerWalletId();
        e.sellerWalletId = d.sellerWalletId();
        e.idempotencyKey = d.idempotencyKey();
        e.assetRegistryId = d.assetRegistryId();
        e.assetId = d.assetId();
        e.assetQuantityUnits = d.assetQuantityUnits();
        e.cashAmountMinor = d.cashAmountMinor();
        e.sweptToDepositMinor = d.sweptToDepositMinor();
        e.currency = d.currency();
        e.custodyTxRef = d.custodyTxRef();
        e.dryRun = d.dryRun();
        e.status = d.status();
        e.auditId = d.auditId();
        e.eventId = d.eventId();
        e.traceparent = d.traceparent();
        e.reqHash = d.reqHash();
        e.responseJson = d.responseJson();
        e.occurredAt = d.occurredAt();
        return e;
    }

    public CbdcTokenisedAssetDvp toDomain() {
        return new CbdcTokenisedAssetDvp(
                dvpOrderId,
                executionId,
                buyerWalletId,
                sellerWalletId,
                idempotencyKey,
                assetRegistryId,
                assetId,
                assetQuantityUnits,
                cashAmountMinor,
                sweptToDepositMinor,
                currency,
                custodyTxRef,
                dryRun,
                status,
                auditId,
                eventId,
                traceparent,
                reqHash,
                responseJson,
                occurredAt
        );
    }
}
