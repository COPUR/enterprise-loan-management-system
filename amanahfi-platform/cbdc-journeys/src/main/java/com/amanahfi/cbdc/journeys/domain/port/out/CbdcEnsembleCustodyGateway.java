package com.amanahfi.cbdc.journeys.domain.port.out;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Port for Ensemble-style tokenised asset registry atomic DvP delivery confirmation.
 */
public interface CbdcEnsembleCustodyGateway {

    record DeliveryReceipt(String custodyTxRef, boolean dryRun, Instant deliveredAt) {
    }

    DeliveryReceipt executeAtomicAssetDelivery(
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
    );
}
