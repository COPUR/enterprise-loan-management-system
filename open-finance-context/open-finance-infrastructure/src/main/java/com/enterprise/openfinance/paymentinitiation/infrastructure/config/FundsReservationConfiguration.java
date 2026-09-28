package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.funds.InMemoryFundsReservationAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.funds.MeteredFundsReservationAdapter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.funds.UnavailableFundsReservationAdapter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;

/**
 * Selects the funds reservation adapter. Memory mode defaults to the sandbox simulator; a
 * durable persistence mode must choose explicitly, so a release never accepts payments against
 * fictitious per-replica balances by accident. A future core-banking adapter is another case.
 */
@Configuration
public class FundsReservationConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(FundsReservationConfiguration.class);
    private static final String SIMULATOR = "simulator";
    private static final String UNAVAILABLE = "unavailable";
    private static final String MEMORY = "memory";

    @Bean
    public FundsReservationPort fundsReservationPort(
            @Value("${open-finance.funds.reservation.mode:}") String mode,
            @Value("${open-finance.persistence.mode:memory}") String persistenceMode,
            MeterRegistry meterRegistry
    ) {
        return new MeteredFundsReservationAdapter(reservationAdapter(mode, persistenceMode), meterRegistry);
    }

    private static FundsReservationPort reservationAdapter(String mode, String persistenceMode) {
        return switch (effectiveMode(mode, persistenceMode)) {
            case SIMULATOR -> {
                if (!MEMORY.equals(persistenceMode)) {
                    LOG.warn("Funds reservation uses the simulator: sandbox only; balances are per-replica and non-authoritative");
                }
                yield new InMemoryFundsReservationAdapter();
            }
            case UNAVAILABLE -> new UnavailableFundsReservationAdapter();
            default -> throw new IllegalStateException(
                    "Unsupported open-finance.funds.reservation.mode '" + mode.trim()
                            + "'; supported values are 'unavailable' and 'simulator'");
        };
    }

    private static String effectiveMode(String mode, String persistenceMode) {
        if (mode != null && !mode.isBlank()) {
            return mode.trim().toLowerCase(Locale.ROOT);
        }
        if (MEMORY.equals(persistenceMode)) {
            return SIMULATOR;
        }
        throw new IllegalStateException(
                "open-finance.funds.reservation.mode (OPF_FUNDS_RESERVATION_MODE) must be set explicitly when "
                        + "open-finance.persistence.mode is '" + persistenceMode + "'; supported values are "
                        + "'unavailable' and 'simulator' (sandbox only)");
    }
}
