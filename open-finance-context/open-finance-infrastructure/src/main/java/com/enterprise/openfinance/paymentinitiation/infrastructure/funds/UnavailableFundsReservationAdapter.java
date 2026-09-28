package com.enterprise.openfinance.paymentinitiation.infrastructure.funds;

import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;

import java.math.BigDecimal;

/**
 * Fail-closed stand-in until an authoritative core-banking reservation adapter exists:
 * immediate payments are refused (503) and nothing is held, so release has nothing to undo.
 */
public class UnavailableFundsReservationAdapter implements FundsReservationPort {

    @Override
    public boolean reserve(String debtorAccountId, BigDecimal amount, String currency, String reservationReference) {
        throw new FundsReservationUnavailableException("Funds reservation is not configured");
    }

    @Override
    public void release(String reservationReference) {
        // Nothing was reserved.
    }
}
