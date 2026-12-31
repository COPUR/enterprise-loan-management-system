package com.amanahfi.cbdc.journeys.rtgs.domain.model;

import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;

import java.util.Locale;

/**
 * DD-01 Digital Dirham <-> Montran RTGS wholesale operation categories.
 */
public enum CbdcRtgsOperationType {
    MINT_ISSUANCE,
    BURN_REDEMPTION,
    HIGH_VALUE_LIQUIDITY_TRANSFER;

    public boolean debitsCbdcWalletBeforeDispatch() {
        return this == BURN_REDEMPTION || this == HIGH_VALUE_LIQUIDITY_TRANSFER;
    }

    public boolean creditsCbdcWalletOnSettlement() {
        return this == MINT_ISSUANCE;
    }

    public static CbdcRtgsOperationType parse(String raw) throws CbdcRtgsBusinessException {
        if (raw == null || raw.isBlank()) {
            throw new CbdcRtgsBusinessException(
                    400,
                    "rtgs_operation_type_invalid",
                    "operationType is required (MINT_ISSUANCE, BURN_REDEMPTION, or HIGH_VALUE_LIQUIDITY_TRANSFER)"
            );
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (CbdcRtgsOperationType value : values()) {
            if (value.name().equals(normalized)) {
                return value;
            }
        }
        throw new CbdcRtgsBusinessException(
                422,
                "rtgs_operation_type_invalid",
                "Unsupported Montran RTGS operationType: " + raw
        );
    }
}
