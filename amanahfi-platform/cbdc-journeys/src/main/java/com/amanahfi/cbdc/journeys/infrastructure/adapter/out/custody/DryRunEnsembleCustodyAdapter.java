package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.custody;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcEnsembleCustodyGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Twelve-Factor Ensemble tokenised asset custody adapter controlled via CBDC_JOURNEYS_ENSEMBLE_DRY_RUN.
 */
@Component
public class DryRunEnsembleCustodyAdapter implements CbdcEnsembleCustodyGateway {

    private final boolean dryRun;
    private final Clock clock;

    public DryRunEnsembleCustodyAdapter(
            @Value("${amanahfi.cbdc.journeys.ensemble.dry-run:true}") boolean dryRun,
            Clock clock
    ) {
        this.dryRun = dryRun;
        this.clock = clock;
    }

    @Override
    public DeliveryReceipt executeAtomicAssetDelivery(
            String dvpOrderId,
            String buyerWalletId,
            String sellerWalletId,
            String assetRegistryId,
            String assetId,
            BigInteger assetQuantityUnits,
            BigInteger cashAmountMinor,
            String currency,
            boolean simulateDeliveryFailure,
            String traceparent
    ) {
        if (!dryRun) {
            throw new CbdcJourneyException(503, "ensemble_custody_unavailable",
                    "Live Ensemble asset custody registry is not configured");
        }
        if (simulateDeliveryFailure
                || (assetId != null && assetId.trim().toUpperCase().startsWith("UNAVAILABLE"))) {
            throw new CbdcJourneyDeniedException(422, "dvp_asset_delivery_failed",
                    "Tokenised asset delivery failed on registry " + assetRegistryId + " for asset " + assetId);
        }
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return new DeliveryReceipt("ens-dry-" + suffix, true, Instant.now(clock));
    }
}
