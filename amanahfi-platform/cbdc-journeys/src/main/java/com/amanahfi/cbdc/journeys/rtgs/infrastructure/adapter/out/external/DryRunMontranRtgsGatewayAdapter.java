package com.amanahfi.cbdc.journeys.rtgs.infrastructure.adapter.out.external;

import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsLiquidityRail;
import com.amanahfi.cbdc.journeys.rtgs.domain.port.out.CbdcMontranRtgsGatewayPort;
import com.amanahfi.cbdc.journeys.rtgs.infrastructure.config.CbdcMontranRtgsProperties;
import org.springframework.stereotype.Component;

/**
 * Dry-run & fail-closed live guard adapter for CBUAE next-generation Montran RTGS DD-01 mint/burn & liquidity operations.
 * Until CBUAE publishes the live Montran RTGS technical specification and mTLS endpoint credentials,
 * non-dry-run requests fail closed with HTTP 503 rtgs_montran_unavailable.
 */
@Component
public class DryRunMontranRtgsGatewayAdapter implements CbdcMontranRtgsGatewayPort {

    private final CbdcMontranRtgsProperties properties;

    public DryRunMontranRtgsGatewayAdapter(CbdcMontranRtgsProperties properties) {
        this.properties = properties;
    }

    @Override
    public RtgsDispatchReceipt dispatchInstruction(RtgsDispatchRequest request)
            throws CbdcRtgsBusinessException {
        if (!properties.isDryRun()) {
            throw new CbdcRtgsBusinessException(
                    503,
                    "rtgs_montran_unavailable",
                    "Live CBUAE Montran next-generation RTGS mTLS transport is not provisioned; failing closed"
            );
        }
        String uetr = "montran-uetr-dryrun-" + request.operationType().name().toLowerCase() + "-" + request.instructionId();
        return new RtgsDispatchReceipt(uetr, true, CbdcRtgsLiquidityRail.ISO_PACS_009);
    }
}
