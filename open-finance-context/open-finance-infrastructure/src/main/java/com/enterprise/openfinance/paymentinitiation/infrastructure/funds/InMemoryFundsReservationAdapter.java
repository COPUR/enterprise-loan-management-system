package com.enterprise.openfinance.paymentinitiation.infrastructure.funds;

import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Sandbox funds simulator (ADR-012 Decision 6). Balances are seeded, per replica and not
 * authoritative, so it is created only by {@code FundsReservationConfiguration} for memory mode
 * or an explicit sandbox opt-in, never by component scanning.
 */
public class InMemoryFundsReservationAdapter implements FundsReservationPort {

    private final Map<String, BigDecimal> balances = new HashMap<>();
    private final Map<String, Hold> holds = new HashMap<>();

    public InMemoryFundsReservationAdapter() {
        balances.put("ACC-DEBTOR-001", new BigDecimal("10000.00"));
        balances.put("ACC-LOW-001", new BigDecimal("50.00"));
    }

    @Override
    public synchronized boolean reserve(
            String debtorAccountId,
            BigDecimal amount,
            String currency,
            String reservationReference
    ) {
        if (reservationReference == null || reservationReference.isBlank()) {
            throw new IllegalArgumentException("reservationReference is required");
        }
        if (debtorAccountId == null || amount == null) {
            return false;
        }
        Hold existing = holds.get(reservationReference);
        if (existing != null) {
            if (!existing.matches(debtorAccountId, amount, currency)) {
                throw new IllegalStateException("Funds reservation reference conflict");
            }
            return true;
        }
        BigDecimal current = balances.getOrDefault(debtorAccountId, BigDecimal.ZERO);
        if (current.compareTo(amount) < 0) {
            return false;
        }
        balances.put(debtorAccountId, current.subtract(amount));
        holds.put(reservationReference, new Hold(debtorAccountId, amount, currency));
        return true;
    }

    @Override
    public synchronized void release(String reservationReference) {
        Hold hold = holds.remove(reservationReference);
        if (hold != null) {
            balances.merge(hold.debtorAccountId(), hold.amount(), BigDecimal::add);
        }
    }

    private record Hold(String debtorAccountId, BigDecimal amount, String currency) {
        boolean matches(String otherAccountId, BigDecimal otherAmount, String otherCurrency) {
            return debtorAccountId.equals(otherAccountId)
                    && amount.compareTo(otherAmount) == 0
                    && Objects.equals(currency, otherCurrency);
        }
    }
}
