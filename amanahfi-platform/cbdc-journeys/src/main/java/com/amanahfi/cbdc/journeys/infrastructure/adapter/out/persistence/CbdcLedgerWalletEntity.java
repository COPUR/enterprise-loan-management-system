package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigInteger;
import java.time.LocalDate;

@Entity
@Table(name = "cbdc_ledger_wallets")
public class CbdcLedgerWalletEntity {

    @Id
    @Column(name = "wallet_id", length = 128)
    private String walletId;

    @Column(name = "owner_subject", length = 255, updatable = false)
    private String ownerSubject;

    @Column(name = "lfi_code", nullable = false, length = 64)
    private String lfiCode;

    @Column(name = "linked_deposit_account_id", length = 128)
    private String linkedDepositAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier", nullable = false, length = 16)
    private CbdcWalletTier tier;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger balanceMinor;

    @Column(name = "deposit_swept_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger depositSweptMinor;

    @Column(name = "offline_balance_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger offlineBalanceMinor;

    @Column(name = "offline_cap_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger offlineCapMinor;

    @Column(name = "daily_spent_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger dailySpentMinor = BigInteger.ZERO;

    @Column(name = "daily_spent_date")
    private LocalDate dailySpentDate;

    @Column(name = "frozen", nullable = false)
    private boolean frozen;

    @Column(name = "freeze_reason", length = 256)
    private String freezeReason;

    @Version
    private Long version;

    protected CbdcLedgerWalletEntity() {
    }

    public static CbdcLedgerWalletEntity fromDomain(CbdcLedgerWallet w) {
        CbdcLedgerWalletEntity e = new CbdcLedgerWalletEntity();
        e.walletId = w.getWalletId();
        e.ownerSubject = w.getOwner() == null ? null : w.getOwner().subject();
        e.lfiCode = w.getLfiCode();
        e.linkedDepositAccountId = w.getLinkedDepositAccountId();
        e.tier = w.getTier();
        e.currency = w.getCurrency();
        e.balanceMinor = w.getBalanceMinor();
        e.depositSweptMinor = w.getDepositSweptMinor();
        e.offlineBalanceMinor = w.getOfflineBalanceMinor();
        e.offlineCapMinor = w.getOfflineCapMinor();
        e.dailySpentMinor = w.getDailySpentMinor();
        e.dailySpentDate = w.getDailySpentDate();
        e.frozen = w.isFrozen();
        e.freezeReason = w.getFreezeReason();
        e.version = w.getVersion();
        return e;
    }

    public CbdcLedgerWallet toDomain() {
        return new CbdcLedgerWallet(
                ownerSubject == null ? null : CbdcWalletOwner.of(ownerSubject),
                walletId, lfiCode, linkedDepositAccountId, tier, currency,
                balanceMinor, depositSweptMinor, offlineBalanceMinor, offlineCapMinor,
                dailySpentMinor, dailySpentDate, frozen, freezeReason, version
        );
    }
}
