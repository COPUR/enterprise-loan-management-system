package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;

public class CbdcLedgerWallet {

    private final String walletId;
    private final String lfiCode;
    private final String linkedDepositAccountId;
    private CbdcWalletTier tier;
    private final String currency;
    private BigInteger balanceMinor;
    private BigInteger depositSweptMinor;
    private BigInteger offlineBalanceMinor;
    private final BigInteger offlineCapMinor;
    private boolean frozen;
    private String freezeReason;
    private Long version;

    public CbdcLedgerWallet(
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            BigInteger balanceMinor,
            BigInteger depositSweptMinor,
            BigInteger offlineBalanceMinor,
            BigInteger offlineCapMinor,
            boolean frozen,
            String freezeReason,
            Long version
    ) {
        this.walletId = walletId;
        this.lfiCode = lfiCode;
        this.linkedDepositAccountId = linkedDepositAccountId;
        this.tier = tier;
        this.currency = currency;
        this.balanceMinor = balanceMinor;
        this.depositSweptMinor = depositSweptMinor;
        this.offlineBalanceMinor = offlineBalanceMinor;
        this.offlineCapMinor = offlineCapMinor;
        this.frozen = frozen;
        this.freezeReason = freezeReason;
        this.version = version;
    }

    public static CbdcLedgerWallet openAtLfi(
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency
    ) {
        return new CbdcLedgerWallet(
                walletId,
                lfiCode,
                linkedDepositAccountId,
                tier,
                currency,
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.ZERO,
                tier.offlineCapMinor(),
                false,
                null,
                null
        );
    }

    public BigInteger fundWithReverseWaterfall(BigInteger amountMinor) {
        assertActive();
        BigInteger total = balanceMinor.add(amountMinor);
        BigInteger cap = tier.maxHoldingMinor();
        if (total.compareTo(cap) > 0) {
            BigInteger swept = total.subtract(cap);
            this.balanceMinor = cap;
            this.depositSweptMinor = this.depositSweptMinor.add(swept);
            return swept;
        }
        this.balanceMinor = total;
        return BigInteger.ZERO;
    }

    public void debitForTransfer(BigInteger amountMinor, boolean enforceTierPerTx) {
        assertActive();
        if (enforceTierPerTx && amountMinor.compareTo(tier.perTxCapMinor()) > 0) {
            throw new CbdcJourneyDeniedException(422, "tier_per_tx_limit_exceeded",
                    "Amount exceeds LFI wallet tier per-transaction cap");
        }
        if (balanceMinor.compareTo(amountMinor) < 0) {
            throw new CbdcJourneyDeniedException(422, "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance");
        }
        this.balanceMinor = this.balanceMinor.subtract(amountMinor);
    }

    public void syncOfflineSpend(BigInteger amountMinor) {
        assertActive();
        BigInteger nextOffline = offlineBalanceMinor.add(amountMinor);
        if (nextOffline.compareTo(offlineCapMinor) > 0) {
            throw new CbdcJourneyDeniedException(422, "offline_cap_exceeded",
                    "Offline fallback spend exceeds wallet offline cap");
        }
        if (balanceMinor.compareTo(amountMinor) < 0) {
            throw new CbdcJourneyDeniedException(422, "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance for offline settlement sync");
        }
        this.offlineBalanceMinor = nextOffline;
        this.balanceMinor = this.balanceMinor.subtract(amountMinor);
    }

    public void assertCurrency(String requestCurrency) {
        if (requestCurrency == null || !this.currency.equalsIgnoreCase(requestCurrency)) {
            throw new CbdcJourneyDeniedException(422, "currency_mismatch",
                    "Request currency " + requestCurrency + " does not match wallet currency " + this.currency);
        }
    }

    public void freeze(String reason) {
        assertActive();
        this.frozen = true;
        this.freezeReason = reason;
    }

    public void assertActive() {
        if (frozen) {
            throw new CbdcJourneyDeniedException(422, "wallet_frozen",
                    "Digital Dirham wallet is frozen: " + freezeReason);
        }
    }

    public String getWalletId() { return walletId; }
    public String getLfiCode() { return lfiCode; }
    public String getLinkedDepositAccountId() { return linkedDepositAccountId; }
    public CbdcWalletTier getTier() { return tier; }
    public String getCurrency() { return currency; }
    public BigInteger getBalanceMinor() { return balanceMinor; }
    public BigInteger getDepositSweptMinor() { return depositSweptMinor; }
    public BigInteger getOfflineBalanceMinor() { return offlineBalanceMinor; }
    public BigInteger getOfflineCapMinor() { return offlineCapMinor; }
    public boolean isFrozen() { return frozen; }
    public String getFreezeReason() { return freezeReason; }
    public Long getVersion() { return version; }
}
