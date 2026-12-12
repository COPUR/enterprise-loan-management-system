package com.bank.loan.domain;

import java.math.BigDecimal;

/**
 * Regulatory loan purpose driving Turkish BSMV and KKDF tax rates (LN-18).
 */
public enum LoanCompliancePurpose {
    CONSUMER_CASH(new BigDecimal("0.1500"), new BigDecimal("0.1500"), true),
    VEHICLE(new BigDecimal("0.1500"), new BigDecimal("0.1500"), true),
    HOUSING(new BigDecimal("0.0000"), new BigDecimal("0.0000"), true),
    COMMERCIAL(new BigDecimal("0.0500"), new BigDecimal("0.0000"), false);

    private final BigDecimal bsmvRate;
    private final BigDecimal kkdfRate;
    private final boolean consumerLoan;

    LoanCompliancePurpose(BigDecimal bsmvRate, BigDecimal kkdfRate, boolean consumerLoan) {
        this.bsmvRate = bsmvRate;
        this.kkdfRate = kkdfRate;
        this.consumerLoan = consumerLoan;
    }

    public BigDecimal getBsmvRate() {
        return bsmvRate;
    }

    public BigDecimal getKkdfRate() {
        return kkdfRate;
    }

    public boolean isConsumerLoan() {
        return consumerLoan;
    }

    public BigDecimal getTotalInterestTaxMultiplier() {
        return BigDecimal.ONE.add(bsmvRate).add(kkdfRate);
    }
}
