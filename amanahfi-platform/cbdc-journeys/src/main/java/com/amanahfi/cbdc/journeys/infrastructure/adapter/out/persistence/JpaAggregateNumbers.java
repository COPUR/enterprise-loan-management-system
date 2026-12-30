package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import java.math.BigDecimal;
import java.math.BigInteger;

public final class JpaAggregateNumbers {

    private JpaAggregateNumbers() {
    }

    public static long toLong(Number value) {
        return value == null ? 0L : value.longValue();
    }

    public static BigInteger toBigInteger(Number value) {
        if (value == null) {
            return BigInteger.ZERO;
        }
        if (value instanceof BigInteger bi) {
            return bi;
        }
        if (value instanceof BigDecimal bd) {
            return bd.toBigInteger();
        }
        return BigInteger.valueOf(value.longValue());
    }
}
