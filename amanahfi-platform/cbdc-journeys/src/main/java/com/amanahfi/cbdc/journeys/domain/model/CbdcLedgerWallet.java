package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.LocalDate;

public class CbdcLedgerWallet {

    private final String walletId;
    /** Non-shareable owner value object; assigned once at opening, never reassigned. Null only for legacy unbound rows. */
    private final CbdcWalletOwner owner;
    private final String lfiCode;
    private final String linkedDepositAccountId;
    private CbdcWalletTier tier;
    private final String currency;
    private BigInteger balanceMinor;
    private BigInteger depositSweptMinor;
    private BigInteger offlineBalanceMinor;
    private BigInteger offlineCapMinor;
    private BigInteger dailySpentMinor;
    private LocalDate dailySpentDate;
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
        this(null,
                walletId, lfiCode, linkedDepositAccountId, tier, currency, balanceMinor, depositSweptMinor,
                offlineBalanceMinor, offlineCapMinor, frozen, freezeReason, version);
    }

    public CbdcLedgerWallet(
            CbdcWalletOwner owner,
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
        this(owner,
                walletId, lfiCode, linkedDepositAccountId, tier, currency, balanceMinor, depositSweptMinor,
                offlineBalanceMinor, offlineCapMinor, BigInteger.ZERO, null, frozen, freezeReason, version);
    }

    public CbdcLedgerWallet(
            CbdcWalletOwner owner,
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            BigInteger balanceMinor,
            BigInteger depositSweptMinor,
            BigInteger offlineBalanceMinor,
            BigInteger offlineCapMinor,
            BigInteger dailySpentMinor,
            LocalDate dailySpentDate,
            boolean frozen,
            String freezeReason,
            Long version
    ) {
        this.owner = owner;
        this.walletId = walletId;
        this.lfiCode = lfiCode;
        this.linkedDepositAccountId = linkedDepositAccountId;
        this.tier = tier;
        this.currency = currency;
        this.balanceMinor = balanceMinor;
        this.depositSweptMinor = depositSweptMinor;
        this.offlineBalanceMinor = offlineBalanceMinor;
        this.offlineCapMinor = offlineCapMinor;
        this.dailySpentMinor = dailySpentMinor == null ? BigInteger.ZERO : dailySpentMinor;
        this.dailySpentDate = dailySpentDate;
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
        return openAtLfi(walletId, lfiCode, linkedDepositAccountId, tier, currency, tier.offlineCapMinor());
    }

    public static CbdcLedgerWallet openAtLfi(
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            BigInteger configuredOfflineCapMinor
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
                configuredOfflineCapMinor,
                false,
                null,
                null
        );
    }

    /** Opens a wallet bound to exactly one owner (the authenticated subject that holds the mandate). */
    public static CbdcLedgerWallet openOwnedAtLfi(
            CbdcWalletOwner owner,
            String walletId,
            String lfiCode,
            String linkedDepositAccountId,
            CbdcWalletTier tier,
            String currency,
            BigInteger configuredOfflineCapMinor
    ) {
        if (owner == null) {
            throw new IllegalArgumentException("Wallet owner is required");
        }
        return new CbdcLedgerWallet(
                owner,
                walletId,
                lfiCode,
                linkedDepositAccountId,
                tier,
                currency,
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.ZERO,
                configuredOfflineCapMinor,
                false,
                null,
                null
        );
    }

    public boolean isOwnedBy(String callerSubject) {
        return owner != null && owner.isSubject(callerSubject);
    }

    /** RBAC/ABAC guard: only the single owner may act on the wallet; unbound legacy wallets fail closed. */
    public void assertOwnedBy(String callerSubject) {
        if (owner == null) {
            throw new CbdcJourneyDeniedException(403, "wallet_owner_unbound",
                    "Wallet has no bound owner; operation refused");
        }
        if (!owner.isSubject(callerSubject)) {
            throw new CbdcJourneyDeniedException(403, "wallet_ownership_violation",
                    "Authenticated caller does not own the source wallet");
        }
    }

    public BigInteger fundWithReverseWaterfall(BigInteger amountMinor) {
        return fundWithReverseWaterfall(amountMinor, tier.maxHoldingMinor());
    }

    public BigInteger fundWithReverseWaterfall(BigInteger amountMinor, BigInteger configuredMaxHoldingMinor) {
        assertActive();
        BigInteger total = balanceMinor.add(amountMinor);
        BigInteger cap = configuredMaxHoldingMinor != null ? configuredMaxHoldingMinor : tier.maxHoldingMinor();
        if (total.compareTo(cap) > 0) {
            BigInteger swept = total.subtract(cap);
            this.balanceMinor = cap;
            this.depositSweptMinor = this.depositSweptMinor.add(swept);
            return swept;
        }
        this.balanceMinor = total;
        return BigInteger.ZERO;
    }

    public boolean hasLinkedDepositAccount() {
        return linkedDepositAccountId != null && !linkedDepositAccountId.isBlank();
    }

    public BigInteger receiveIncomingWithSweep(BigInteger amountMinor, BigInteger configuredMaxHoldingMinor) {
        BigInteger swept = computeIncomingSweepExcess(amountMinor, configuredMaxHoldingMinor);
        if (swept.compareTo(BigInteger.ZERO) > 0) {
            BigInteger cap = configuredMaxHoldingMinor != null ? configuredMaxHoldingMinor : tier.maxHoldingMinor();
            this.balanceMinor = cap;
            this.depositSweptMinor = this.depositSweptMinor.add(swept);
            return swept;
        }
        this.balanceMinor = this.balanceMinor.add(amountMinor);
        return BigInteger.ZERO;
    }

    public void assertCanReceiveIncomingWithSweep(BigInteger amountMinor, BigInteger configuredMaxHoldingMinor) {
        computeIncomingSweepExcess(amountMinor, configuredMaxHoldingMinor);
    }

    private BigInteger computeIncomingSweepExcess(BigInteger amountMinor, BigInteger configuredMaxHoldingMinor) {
        assertActive();
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Incoming transfer amountMinor must be positive");
        }
        BigInteger cap = configuredMaxHoldingMinor != null ? configuredMaxHoldingMinor : tier.maxHoldingMinor();
        BigInteger projected = this.balanceMinor.add(amountMinor);
        if (projected.compareTo(cap) > 0) {
            BigInteger swept = projected.subtract(cap);
            if (!hasLinkedDepositAccount()) {
                throw new CbdcJourneyDeniedException(422, "no_linked_deposit_account",
                        "Wallet " + walletId + " has no linked deposit account to sweep excess " + swept);
            }
            return swept;
        }
        return BigInteger.ZERO;
    }

    public void creditStrictWithinHoldingLimit(BigInteger amountMinor, BigInteger configuredMaxHoldingMinor) {
        assertActive();
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Funding amountMinor must be positive");
        }
        BigInteger cap = configuredMaxHoldingMinor != null ? configuredMaxHoldingMinor : tier.maxHoldingMinor();
        BigInteger projected = this.balanceMinor.add(amountMinor);
        if (projected.compareTo(cap) > 0) {
            throw new CbdcJourneyDeniedException(422, "holding_limit_exceeded",
                    "Funding rejected: wallet balance " + this.balanceMinor
                            + " plus amount " + amountMinor + " (" + projected
                            + ") exceeds " + this.tier.name() + " holding limit " + cap);
        }
        this.balanceMinor = projected;
    }

    public void debitForTransfer(BigInteger amountMinor, boolean enforceTierPerTx) {
        debitForTransfer(amountMinor, enforceTierPerTx, tier.perTxCapMinor());
    }

    public void debitForTransfer(BigInteger amountMinor, boolean enforceTierPerTx, BigInteger configuredPerTxCapMinor) {
        debitForTransfer(amountMinor, enforceTierPerTx, configuredPerTxCapMinor, null, null);
    }

    public void debitForTransfer(
            BigInteger amountMinor,
            boolean enforceTierCaps,
            BigInteger configuredPerTxCapMinor,
            BigInteger configuredDailyCapMinor,
            LocalDate windowDate
    ) {
        BigInteger nextDailySpent = validateDebitAndComputeDailySpent(
                amountMinor, enforceTierCaps, configuredPerTxCapMinor, configuredDailyCapMinor, windowDate);
        this.balanceMinor = this.balanceMinor.subtract(amountMinor);
        recordDailySpent(windowDate, nextDailySpent);
    }

    public void assertCanDebitForTransfer(
            BigInteger amountMinor,
            boolean enforceTierCaps,
            BigInteger configuredPerTxCapMinor,
            BigInteger configuredDailyCapMinor,
            LocalDate windowDate
    ) {
        validateDebitAndComputeDailySpent(
                amountMinor, enforceTierCaps, configuredPerTxCapMinor, configuredDailyCapMinor, windowDate);
    }

    private BigInteger validateDebitAndComputeDailySpent(
            BigInteger amountMinor,
            boolean enforceTierCaps,
            BigInteger configuredPerTxCapMinor,
            BigInteger configuredDailyCapMinor,
            LocalDate windowDate
    ) {
        assertActive();
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Transfer amountMinor must be positive");
        }
        BigInteger perTxCap = configuredPerTxCapMinor != null ? configuredPerTxCapMinor : tier.perTxCapMinor();
        if (enforceTierCaps && amountMinor.compareTo(perTxCap) > 0) {
            throw new CbdcJourneyDeniedException(422, "tier_per_tx_limit_exceeded",
                    "Amount exceeds LFI wallet tier per-transaction cap");
        }
        BigInteger nextDailySpent = checkDailyCap(amountMinor, enforceTierCaps ? configuredDailyCapMinor : null, windowDate);
        if (balanceMinor.compareTo(amountMinor) < 0) {
            throw new CbdcJourneyDeniedException(422, "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance");
        }
        return nextDailySpent;
    }

    private BigInteger checkDailyCap(BigInteger amountMinor, BigInteger configuredDailyCapMinor, LocalDate windowDate) {
        BigInteger effectiveDailySpent = (windowDate != null && windowDate.equals(dailySpentDate))
                ? dailySpentMinor
                : BigInteger.ZERO;
        BigInteger nextDailySpent = effectiveDailySpent.add(amountMinor);
        if (configuredDailyCapMinor != null && nextDailySpent.compareTo(configuredDailyCapMinor) > 0) {
            throw new CbdcJourneyDeniedException(422, "daily_limit_exceeded",
                    "Amount exceeds LFI wallet tier dailyCapMinor " + configuredDailyCapMinor);
        }
        return nextDailySpent;
    }

    private void recordDailySpent(LocalDate windowDate, BigInteger nextDailySpent) {
        if (windowDate != null) {
            this.dailySpentDate = windowDate;
            this.dailySpentMinor = nextDailySpent;
        }
    }

    /** Upgrades wallet KYC tier monotonically when active; downgrades or no-op transitions are refused. */
    public CbdcWalletTier upgradeTier(CbdcWalletTier targetTier, BigInteger configuredOfflineCapMinor) {
        assertActive();
        if (targetTier == null || targetTier.ordinal() <= this.tier.ordinal()) {
            throw new CbdcJourneyDeniedException(422, "invalid_tier_transition",
                    "Target KYC tier must be higher than current tier " + this.tier.name());
        }
        CbdcWalletTier previous = this.tier;
        this.tier = targetTier;
        if (configuredOfflineCapMinor != null) {
            this.offlineCapMinor = configuredOfflineCapMinor;
        }
        return previous;
    }

    /** Explicitly sweeps wallet excess above {@code retainCapMinor} back 1:1 to the linked deposit account. */
    public BigInteger sweepExcessToLinkedDeposit(BigInteger retainCapMinor) {
        assertActive();
        if (retainCapMinor == null || retainCapMinor.compareTo(BigInteger.ZERO) < 0) {
            throw new CbdcJourneyException(400, "invalid_retain_cap", "retainCapMinor must be zero or positive");
        }
        if (this.balanceMinor.compareTo(retainCapMinor) <= 0) {
            return BigInteger.ZERO;
        }
        if (!hasLinkedDepositAccount()) {
            throw new CbdcJourneyDeniedException(422, "no_linked_deposit_account",
                    "Wallet " + walletId + " has no linked deposit account to sweep excess");
        }
        BigInteger swept = this.balanceMinor.subtract(retainCapMinor);
        this.balanceMinor = retainCapMinor;
        this.depositSweptMinor = this.depositSweptMinor.add(swept);
        return swept;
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

    /**
     * Locks online Digital Dirham balance into the wallet's offline hardware/SIM/card pocket within configured cap.
     */
    public void provisionOfflineBalance(BigInteger amountMinor, BigInteger configuredOfflineCapMinor) {
        assertActive();
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Offline provision amountMinor must be positive");
        }
        BigInteger cap = configuredOfflineCapMinor != null ? configuredOfflineCapMinor : this.offlineCapMinor;
        BigInteger nextOffline = this.offlineBalanceMinor.add(amountMinor);
        if (nextOffline.compareTo(cap) > 0) {
            throw new CbdcJourneyDeniedException(422, "offline_cap_exceeded",
                    "Requested offline provision (" + nextOffline + ") exceeds wallet offline cap " + cap);
        }
        if (this.balanceMinor.compareTo(amountMinor) < 0) {
            throw new CbdcJourneyDeniedException(422, "insufficient_cbdc_balance",
                    "Insufficient Digital Dirham balance for offline pocket provisioning");
        }
        this.balanceMinor = this.balanceMinor.subtract(amountMinor);
        this.offlineBalanceMinor = nextOffline;
    }

    /**
     * Deducts reconciled offline spend from the wallet's provisioned offline pocket, enforcing daily cap when provided.
     */
    public void consumeOfflineBalance(BigInteger amountMinor) {
        consumeOfflineBalance(amountMinor, null, null);
    }

    public void consumeOfflineBalance(
            BigInteger amountMinor,
            BigInteger configuredDailyCapMinor,
            LocalDate windowDate
    ) {
        assertActive();
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Offline payment amountMinor must be positive");
        }
        BigInteger nextDailySpent = checkDailyCap(amountMinor, configuredDailyCapMinor, windowDate);
        if (this.offlineBalanceMinor.compareTo(amountMinor) < 0) {
            throw new CbdcJourneyDeniedException(422, "insufficient_offline_balance",
                    "Insufficient offline Digital Dirham balance (" + this.offlineBalanceMinor + ") for " + amountMinor);
        }
        this.offlineBalanceMinor = this.offlineBalanceMinor.subtract(amountMinor);
        recordDailySpent(windowDate, nextDailySpent);
    }

    /**
     * Immediately freezes a wallet upon detecting offline double-spend or voucher equivocation.
     */
    public void freezeForDoubleSpend(String reason) {
        this.frozen = true;
        this.freezeReason = reason;
    }

    public void assertCurrency(String requestCurrency) {
        if (requestCurrency == null || !this.currency.equalsIgnoreCase(requestCurrency)) {
            throw new CbdcJourneyDeniedException(422, "currency_mismatch",
                    "Request currency " + requestCurrency + " does not match wallet currency " + this.currency);
        }
    }

    /** Defunds the full active balance back to a redemption rail on non-resident tourist exit (CB-13). */
    public BigInteger defundAllOnExit() {
        assertActive();
        BigInteger total = this.balanceMinor;
        this.balanceMinor = BigInteger.ZERO;
        if (total.compareTo(BigInteger.ZERO) > 0) {
            this.depositSweptMinor = this.depositSweptMinor.add(total);
        }
        return total;
    }

    public void freeze(String reason) {
        assertActive();
        this.frozen = true;
        this.freezeReason = reason;
    }

    public void unfreeze(String reason) {
        if (!frozen) {
            throw new CbdcJourneyDeniedException(422, "wallet_not_frozen",
                    "Digital Dirham wallet is not frozen: " + walletId);
        }
        this.frozen = false;
        this.freezeReason = null;
    }

    public void assertActive() {
        if (frozen) {
            throw new CbdcJourneyDeniedException(422, "wallet_frozen",
                    "Digital Dirham wallet is frozen: " + freezeReason);
        }
    }

    public void assertActiveForP2p(String role) {
        if (frozen) {
            throw new CbdcJourneyDeniedException(409, "wallet_frozen",
                    "Digital Dirham " + role + " wallet " + walletId + " is frozen: " + freezeReason);
        }
    }

    public String getWalletId() { return walletId; }
    public CbdcWalletOwner getOwner() { return owner; }
    public String getLfiCode() { return lfiCode; }
    public String getLinkedDepositAccountId() { return linkedDepositAccountId; }
    public CbdcWalletTier getTier() { return tier; }
    public String getCurrency() { return currency; }
    public BigInteger getBalanceMinor() { return balanceMinor; }
    public BigInteger getDepositSweptMinor() { return depositSweptMinor; }
    public BigInteger getOfflineBalanceMinor() { return offlineBalanceMinor; }
    public BigInteger getOfflineCapMinor() { return offlineCapMinor; }
    public BigInteger getDailySpentMinor() { return dailySpentMinor; }
    public LocalDate getDailySpentDate() { return dailySpentDate; }
    public boolean isFrozen() { return frozen; }
    public String getFreezeReason() { return freezeReason; }
    public Long getVersion() { return version; }
}
