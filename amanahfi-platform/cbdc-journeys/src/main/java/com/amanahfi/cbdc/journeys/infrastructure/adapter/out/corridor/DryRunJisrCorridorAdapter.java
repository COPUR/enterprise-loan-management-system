package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.corridor;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrCorridorGateway;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcJisrProperties;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.time.Clock;
import java.util.UUID;

@Component
public class DryRunJisrCorridorAdapter implements CbdcJisrCorridorGateway {

    private final CbdcJisrProperties properties;
    private final Clock clock;

    public DryRunJisrCorridorAdapter(CbdcJisrProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public BilateralSettlementReceipt settleBilateral(BilateralSettlementCommand command) {
        if (!properties.isDryRun()) {
            if (!properties.hasValidLiveCorridorConfig()) {
                throw new CbdcJourneyException(503, "jisr_corridor_unavailable",
                        "Live Jisr corridor requires HTTPS baseUrl and mTLS configuration");
            }
            throw new CbdcJourneyException(503, "jisr_corridor_unavailable",
                    "Live external Jisr corridor transport is not yet onboarded");
        }
        long fxRateBps = command.corridor().fxRateBps();
        BigInteger targetAmountMinor = command.corridor().convertToTargetMinor(command.sourceAmountMinor());
        String txRef = "JISR-DRY-" + command.corridor().name() + "-" + UUID.randomUUID().toString().substring(0, 8);
        return new BilateralSettlementReceipt(
                txRef,
                fxRateBps,
                targetAmountMinor,
                true,
                "ISO20022-pacs.008",
                clock.instant()
        );
    }
}
