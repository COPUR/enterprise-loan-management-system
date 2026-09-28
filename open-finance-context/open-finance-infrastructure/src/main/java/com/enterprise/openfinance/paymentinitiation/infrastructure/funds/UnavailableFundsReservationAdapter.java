package com.enterprise.openfinance.paymentinitiation.infrastructure.funds;

import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;

import java.math.BigDecimal;

/**
 * Fail-closed stand-in until an authoritative core-banking reservation adapter exists:
 * immediate payments are refused (503) and nothing is held, so release has nothing to undo.
 */
public class UnavailableFundsReservationAdapter implements FundsReservationPort {

    @Override
    public FundsReservationOutcome reserve(
            String debtorAccountId,
            BigDecimal amount,
            String currency,
            String reservationReference
    ) {
        throw new FundsReservationUnavailableException("Funds reservation is not configured");
    }

    @Override
    public boolean release(String reservationReference) {
        return false; // Nothing was reserved.
    }
}
