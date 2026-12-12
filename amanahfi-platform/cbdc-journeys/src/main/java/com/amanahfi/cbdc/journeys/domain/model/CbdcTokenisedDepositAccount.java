package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Interoperable LFI tokenised deposit ledger balance (e-HKD+ two-tier interoperability, CB-10).
 */
public class CbdcTokenisedDepositAccount {

    private final String tokenAccountId;
    private final String walletId;
    private final String issuerBankCode;
    private final String currency;
    private BigInteger tokenisedBalanceMinor;
    private final Instant createdAt;
    private Instant updatedAt;
    private final Long version;

    public CbdcTokenisedDepositAccount(
            String tokenAccountId,
            String walletId,
            String issuerBankCode,
            String currency,
            BigInteger tokenisedBalanceMinor,
            Instant createdAt,
            Instant updatedAt,
            Long version
    ) {
        this.tokenAccountId = tokenAccountId;
        this.walletId = walletId;
        this.issuerBankCode = issuerBankCode;
        this.currency = currency;
        this.tokenisedBalanceMinor = tokenisedBalanceMinor;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    public static CbdcTokenisedDepositAccount open(
            String tokenAccountId,
            String walletId,
            String issuerBankCode,
            String currency,
            Instant now
    ) {
        if (tokenAccountId == null || tokenAccountId.isBlank()
                || walletId == null || walletId.isBlank()
                || issuerBankCode == null || issuerBankCode.isBlank()
                || currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "tokenAccountId, walletId, issuerBankCode, and currency are required");
        }
        return new CbdcTokenisedDepositAccount(
                tokenAccountId.trim(),
                walletId.trim(),
                issuerBankCode.trim().toUpperCase(),
                currency.trim().toUpperCase(),
                BigInteger.ZERO,
                now,
                now,
                null
        );
    }

    public void mint(BigInteger amountMinor, Instant now) {
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "mint amountMinor must be positive");
        }
        this.tokenisedBalanceMinor = this.tokenisedBalanceMinor.add(amountMinor);
        this.updatedAt = now;
    }

    public void redeem(BigInteger amountMinor, Instant now) {
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "redeem amountMinor must be positive");
        }
        if (this.tokenisedBalanceMinor.compareTo(amountMinor) < 0) {
            throw new CbdcJourneyDeniedException(422, "insufficient_tokenised_deposit_balance",
                    "Insufficient tokenised deposit balance: available=" + this.tokenisedBalanceMinor
                            + ", requested=" + amountMinor);
        }
        this.tokenisedBalanceMinor = this.tokenisedBalanceMinor.subtract(amountMinor);
        this.updatedAt = now;
    }

    public String getTokenAccountId() { return tokenAccountId; }
    public String getWalletId() { return walletId; }
    public String getIssuerBankCode() { return issuerBankCode; }
    public String getCurrency() { return currency; }
    public BigInteger getTokenisedBalanceMinor() { return tokenisedBalanceMinor; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
