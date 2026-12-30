package com.amanahfi.cbdc.journeys.jisrkz.infrastructure.adapter.out.external;

import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;
import com.amanahfi.cbdc.journeys.jisrkz.domain.port.out.CbdcJisrKazakhstanGatewayPort;
import com.amanahfi.cbdc.journeys.jisrkz.infrastructure.config.CbdcJisrKazakhstanProperties;
import org.springframework.stereotype.Component;

/**
 * Dry-run & fail-closed live guard adapter for the Jisr Kazakhstan (NBK lead participant) multi-CBDC corridor.
 * Until live NBK technical API specification and mTLS credentials are provisioned (Gate B), non-dry-run
 * requests fail closed with HTTP 503 jisr_kz_corridor_unavailable.
 */
@Component
public class DryRunJisrKazakhstanGatewayAdapter implements CbdcJisrKazakhstanGatewayPort {

    private final CbdcJisrKazakhstanProperties properties;

    public DryRunJisrKazakhstanGatewayAdapter(CbdcJisrKazakhstanProperties properties) {
        this.properties = properties;
    }

    @Override
    public GatewayDispatchReceipt dispatchSettlement(GatewayDispatchRequest request)
            throws CbdcJisrKazakhstanBusinessException {
        if (!properties.isDryRun()) {
            throw new CbdcJisrKazakhstanBusinessException(
                    503,
                    "jisr_kz_corridor_unavailable",
                    "Live Jisr Kazakhstan (NBK lead participant) mTLS transport is not provisioned; failing closed"
            );
        }
        String gatewayRef = "jisr-nbk-dryrun-" + request.corridorId() + "-" + request.settlementId();
        return new GatewayDispatchReceipt(gatewayRef, true, "pacs.009.001.10");
    }
}
