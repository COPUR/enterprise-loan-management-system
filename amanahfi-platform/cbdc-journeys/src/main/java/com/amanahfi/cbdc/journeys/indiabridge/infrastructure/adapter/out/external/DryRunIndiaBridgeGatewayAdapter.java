package com.amanahfi.cbdc.journeys.indiabridge.infrastructure.adapter.out.external;

import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;
import com.amanahfi.cbdc.journeys.indiabridge.domain.port.out.CbdcIndiaBridgeGatewayPort;
import com.amanahfi.cbdc.journeys.indiabridge.infrastructure.config.CbdcIndiaBridgeProperties;
import org.springframework.stereotype.Component;

/**
 * Simulated-ledger PvP & fail-closed live guard adapter for the CBUAE-RBI bilateral CBDC bridge PoC.
 * Until live RBI bilateral bridge mTLS credentials are provisioned (Gate B), non-dry-run requests
 * fail closed with HTTP 503 india_bridge_corridor_unavailable.
 */
@Component
public class DryRunIndiaBridgeGatewayAdapter implements CbdcIndiaBridgeGatewayPort {

    private final CbdcIndiaBridgeProperties properties;

    public DryRunIndiaBridgeGatewayAdapter(CbdcIndiaBridgeProperties properties) {
        this.properties = properties;
    }

    @Override
    public GatewayDispatchReceipt dispatchPvpSettlement(GatewayDispatchRequest request)
            throws CbdcIndiaBridgeBusinessException {
        if (!properties.isDryRun()) {
            throw new CbdcIndiaBridgeBusinessException(
                    503,
                    "india_bridge_corridor_unavailable",
                    "Live UAE-India (CBUAE-RBI) bilateral CBDC bridge mTLS transport is not provisioned; failing closed"
            );
        }
        String rbiBridgeRef = "rbi-einr-poc-" + request.corridorId() + "-" + request.settlementId();
        return new GatewayDispatchReceipt(rbiBridgeRef, true, "pacs.009.001.10");
    }
}
