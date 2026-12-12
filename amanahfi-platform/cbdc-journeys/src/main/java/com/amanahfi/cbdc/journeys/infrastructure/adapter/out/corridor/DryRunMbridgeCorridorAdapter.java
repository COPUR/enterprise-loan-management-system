package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.corridor;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMbridgeCorridorGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Twelve-Factor mBridge corridor gateway adapter supporting deterministic local/CI dry-run execution
 * controlled strictly via CBDC_JOURNEYS_MBRIDGE_DRY_RUN.
 */
@Component
public class DryRunMbridgeCorridorAdapter implements CbdcMbridgeCorridorGateway {

    private static final Map<String, Long> CORRIDOR_FX_BPS = Map.of(
            "UAE-HK|AED|HKD", 21_250L,
            "UAE-CN|AED|CNY", 19_800L,
            "UAE-TH|AED|THB", 95_000L,
            "UAE-SA|AED|SAR", 10_210L
    );

    private final boolean dryRun;
    private final Clock clock;

    public DryRunMbridgeCorridorAdapter(
            @Value("${amanahfi.cbdc.journeys.mbridge.dry-run:true}") boolean dryRun,
            Clock clock
    ) {
        this.dryRun = dryRun;
        this.clock = clock;
    }

    @Override
    public long quoteFxRateBps(String corridor, String sourceCurrency, String targetCurrency) {
        String key = (corridor == null ? "" : corridor.trim().toUpperCase())
                + "|" + (sourceCurrency == null ? "" : sourceCurrency.trim().toUpperCase())
                + "|" + (targetCurrency == null ? "" : targetCurrency.trim().toUpperCase());
        Long rateBps = CORRIDOR_FX_BPS.get(key);
        if (rateBps == null) {
            throw new CbdcJourneyDeniedException(422, "unsupported_mbridge_corridor",
                    "Unsupported mBridge FX corridor/currency pair: " + key);
        }
        if (!dryRun) {
            throw new CbdcJourneyException(503, "mbridge_node_unavailable",
                    "Live mBridge participant node connection is not configured");
        }
        return rateBps;
    }

    @Override
    public SettlementReceipt settlePvp(
            String quoteId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            BigInteger targetAmountMinor,
            String targetParticipantId,
            String traceparent
    ) {
        quoteFxRateBps(corridor, sourceCurrency, targetCurrency);
        if (!dryRun) {
            throw new CbdcJourneyException(503, "mbridge_node_unavailable",
                    "Live mBridge participant node connection is not configured");
        }
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return new SettlementReceipt("mbr-dry-" + suffix, true, Instant.now(clock));
    }
}
