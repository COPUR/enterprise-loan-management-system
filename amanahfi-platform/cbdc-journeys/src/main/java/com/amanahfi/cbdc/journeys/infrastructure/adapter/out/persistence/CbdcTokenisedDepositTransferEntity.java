package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositDirection;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositTransfer;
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
        name = "cbdc_tokenised_deposit_transfers",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_tok_conv_wallet_idem",
                        columnNames = {"wallet_id", "idempotency_key"}
                )
        },
        indexes = {
                @Index(name = "idx_cbdc_tok_conv_wallet_time", columnList = "wallet_id,occurred_at")
        }
)
public class CbdcTokenisedDepositTransferEntity implements Persistable<String> {

    @Transient
    private boolean newRecord = true;

    @Override
    public String getId() {
        return conversionId;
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
    @Column(name = "conversion_id", length = 128)
    private String conversionId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "token_account_id", nullable = false, length = 128)
    private String tokenAccountId;

    @Column(name = "wallet_id", nullable = false, length = 128)
    private String walletId;

    @Column(name = "issuer_bank_code", nullable = false, length = 64)
    private String issuerBankCode;

    @Column(name = "direction", nullable = false, length = 32)
    private String direction;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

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

    public static CbdcTokenisedDepositTransferEntity fromDomain(CbdcTokenisedDepositTransfer d) {
        CbdcTokenisedDepositTransferEntity e = new CbdcTokenisedDepositTransferEntity();
        e.conversionId = d.conversionId();
        e.executionId = d.executionId();
        e.tokenAccountId = d.tokenAccountId();
        e.walletId = d.walletId();
        e.issuerBankCode = d.issuerBankCode();
        e.direction = d.direction().name();
        e.idempotencyKey = d.idempotencyKey();
        e.currency = d.currency();
        e.amountMinor = d.amountMinor();
        e.sweptToDepositMinor = d.sweptToDepositMinor();
        e.auditId = d.auditId();
        e.eventId = d.eventId();
        e.traceparent = d.traceparent();
        e.reqHash = d.reqHash();
        e.responseJson = d.responseJson();
        e.occurredAt = d.occurredAt();
        return e;
    }

    public CbdcTokenisedDepositTransfer toDomain() {
        return new CbdcTokenisedDepositTransfer(
                conversionId,
                executionId,
                tokenAccountId,
                walletId,
                issuerBankCode,
                CbdcTokenisedDepositDirection.valueOf(direction),
                idempotencyKey,
                currency,
                amountMinor,
                sweptToDepositMinor,
                auditId,
                eventId,
                traceparent,
                reqHash,
                responseJson,
                occurredAt
        );
    }
}
