package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_ledger_entries",
        indexes = {
                @Index(name = "idx_cbdc_ledger_wallet_time", columnList = "wallet_id,occurred_at,entry_id"),
                @Index(name = "idx_cbdc_ledger_execution", columnList = "execution_id"),
                @Index(name = "idx_cbdc_ledger_deposit_time", columnList = "deposit_account_id,occurred_at"),
                @Index(name = "idx_cbdc_ledger_transfer", columnList = "transfer_id")
        }
)
public class CbdcLedgerEntryEntity {

    @Id
    @Column(name = "entry_id", length = 128)
    private String entryId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 32)
    private CbdcLedgerEntry.EntryType entryType;

    @Column(name = "wallet_id", nullable = false, length = 128)
    private String walletId;

    @Column(name = "deposit_account_id", length = 128)
    private String depositAccountId;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_after_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger balanceAfterMinor;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "transfer_id", length = 128)
    private String transferId;

    protected CbdcLedgerEntryEntity() {
    }

    public static CbdcLedgerEntryEntity fromDomain(CbdcLedgerEntry entry) {
        CbdcLedgerEntryEntity e = new CbdcLedgerEntryEntity();
        e.entryId = entry.entryId();
        e.executionId = entry.executionId();
        e.entryType = entry.entryType();
        e.walletId = entry.walletId();
        e.depositAccountId = entry.depositAccountId();
        e.amountMinor = entry.amountMinor();
        e.currency = entry.currency();
        e.balanceAfterMinor = entry.balanceAfterMinor();
        e.traceparent = entry.traceparent();
        e.occurredAt = entry.occurredAt();
        e.transferId = entry.transferId();
        return e;
    }

    public CbdcLedgerEntry toDomain() {
        return new CbdcLedgerEntry(
                entryId,
                executionId,
                entryType,
                walletId,
                depositAccountId,
                amountMinor,
                currency,
                balanceAfterMinor,
                traceparent,
                occurredAt,
                transferId
        );
    }
}
