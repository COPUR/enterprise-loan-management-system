package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;

public enum CbdcWalletTier {
    TIER_1(new BigInteger("50000"), new BigInteger("10000"), new BigInteger("25000"), new BigInteger("5000")),
    TIER_2(new BigInteger("250000"), new BigInteger("50000"), new BigInteger("150000"), new BigInteger("25000")),
    TIER_3(new BigInteger("5000000"), new BigInteger("1000000"), new BigInteger("3000000"), new BigInteger("250000")),
    TIER_4(new BigInteger("50000000"), new BigInteger("10000000"), new BigInteger("25000000"), new BigInteger("500000"));

    private final BigInteger maxHoldingMinor;
    private final BigInteger perTxCapMinor;
    private final BigInteger dailyCapMinor;
    private final BigInteger offlineCapMinor;

    CbdcWalletTier(
            BigInteger maxHoldingMinor,
            BigInteger perTxCapMinor,
            BigInteger dailyCapMinor,
            BigInteger offlineCapMinor
    ) {
        this.maxHoldingMinor = maxHoldingMinor;
        this.perTxCapMinor = perTxCapMinor;
        this.dailyCapMinor = dailyCapMinor;
        this.offlineCapMinor = offlineCapMinor;
    }

    public BigInteger maxHoldingMinor() {
        return maxHoldingMinor;
    }

    public BigInteger perTxCapMinor() {
        return perTxCapMinor;
    }

    public BigInteger dailyCapMinor() {
        return dailyCapMinor;
    }

    public BigInteger offlineCapMinor() {
        return offlineCapMinor;
    }
}
