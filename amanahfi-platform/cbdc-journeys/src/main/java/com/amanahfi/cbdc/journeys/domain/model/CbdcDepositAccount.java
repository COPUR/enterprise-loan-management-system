package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;

public class CbdcDepositAccount {

    private final String depositAccountId;
    private final String lfiCode;
    private final String currency;
    private BigInteger balanceMinor;
    private long debitCount;
    private Long version;

    public CbdcDepositAccount(
            String depositAccountId,
            String lfiCode,
            String currency,
            BigInteger balanceMinor,
            long debitCount,
            Long version
    ) {
        this.depositAccountId = depositAccountId;
        this.lfiCode = lfiCode;
        this.currency = currency;
        this.balanceMinor = balanceMinor;
        this.debitCount = debitCount;
        this.version = version;
    }

    public static CbdcDepositAccount open(
            String depositAccountId,
            String lfiCode,
            String currency,
            BigInteger initialBalanceMinor
    ) {
        if (depositAccountId == null || depositAccountId.isBlank()) {
            throw new IllegalArgumentException("depositAccountId is required");
        }
        if (lfiCode == null || lfiCode.isBlank()) {
            throw new IllegalArgumentException("lfiCode is required");
        }
        if (initialBalanceMinor == null || initialBalanceMinor.compareTo(BigInteger.ZERO) < 0) {
            throw new IllegalArgumentException("initialBalanceMinor must be non-negative");
        }
        return new CbdcDepositAccount(
                depositAccountId.trim(),
                lfiCode.trim(),
                currency.trim().toUpperCase(),
                initialBalanceMinor,
                0L,
                null
        );
    }

    public void assertCurrency(String requestCurrency) {
        if (requestCurrency == null || !this.currency.equalsIgnoreCase(requestCurrency)) {
            throw new CbdcJourneyDeniedException(422, "currency_mismatch",
                    "Request currency " + requestCurrency + " does not match deposit currency " + this.currency);
        }
    }

    public void assertSufficientBalance(BigInteger amountMinor) {
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Funding amountMinor must be positive");
        }
        if (this.balanceMinor.compareTo(amountMinor) < 0) {
            throw new CbdcJourneyDeniedException(422, "insufficient_deposit_balance",
                    "Insufficient linked deposit balance in " + this.depositAccountId
                            + ": available=" + this.balanceMinor + ", requested=" + amountMinor);
        }
    }

    public void debit(BigInteger amountMinor) {
        assertSufficientBalance(amountMinor);
        this.balanceMinor = this.balanceMinor.subtract(amountMinor);
        this.debitCount += 1L;
    }

    public void credit(BigInteger amountMinor) {
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Credit amountMinor must be positive");
        }
        this.balanceMinor = this.balanceMinor.add(amountMinor);
    }

    public String getDepositAccountId() { return depositAccountId; }
    public String getLfiCode() { return lfiCode; }
    public String getCurrency() { return currency; }
    public BigInteger getBalanceMinor() { return balanceMinor; }
    public long getDebitCount() { return debitCount; }
    public Long getVersion() { return version; }
}
