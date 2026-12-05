package com.amanahfi.payments.acceptance.support;

import java.util.Objects;

public record MoneyAmount(String decimalAmount, String currency) {

    public MoneyAmount {
        Objects.requireNonNull(decimalAmount, "decimalAmount must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
    }

    public static MoneyAmount parse(String raw) {
        String[] parts = raw.trim().split("\\s+");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Expected '<amount> <CURRENCY>', got: " + raw);
        }
        return new MoneyAmount(parts[0], parts[1]);
    }
}
