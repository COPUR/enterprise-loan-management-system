package com.enterprise.openfinance.paymentinitiation.infrastructure.funds;

import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import java.math.BigDecimal;

/**
 * Counts every reserve and release outcome at the port boundary. The only label is the bounded
 * outcome; account, payment and reservation identifiers never become labels (HLD 11.5).
 */
public class MeteredFundsReservationAdapter implements FundsReservationPort {

    static final String METER = "open.finance.funds.reservation";

    private final FundsReservationPort delegate;
    private final Counter reserved;
    private final Counter insufficient;
    private final Counter unavailable;
    private final Counter released;
    private final Counter releaseFailed;

    public MeteredFundsReservationAdapter(FundsReservationPort delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.reserved = counter(registry, "reserved");
        this.insufficient = counter(registry, "insufficient");
        this.unavailable = counter(registry, "unavailable");
        this.released = counter(registry, "released");
        this.releaseFailed = counter(registry, "release_failed");
    }

    @Override
    public boolean reserve(String debtorAccountId, BigDecimal amount, String currency, String reservationReference) {
        boolean held;
        try {
            held = delegate.reserve(debtorAccountId, amount, currency, reservationReference);
        } catch (FundsReservationUnavailableException exception) {
            unavailable.increment();
            throw exception;
        }
        (held ? reserved : insufficient).increment();
        return held;
    }

    @Override
    public void release(String reservationReference) {
        try {
            delegate.release(reservationReference);
        } catch (RuntimeException exception) {
            releaseFailed.increment();
            throw exception;
        }
        released.increment();
    }

    private static Counter counter(MeterRegistry registry, String outcome) {
        return Counter.builder(METER)
                .description("Funds reservation and compensation outcomes")
                .tag("outcome", outcome)
                .register(registry);
    }
}
