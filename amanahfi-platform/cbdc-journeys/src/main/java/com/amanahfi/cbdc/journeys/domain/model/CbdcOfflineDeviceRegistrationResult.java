package com.amanahfi.cbdc.journeys.domain.model;

import java.time.Instant;

public record CbdcOfflineDeviceRegistrationResult(
        String deviceId,
        String walletId,
        long lastNonce,
        String lastVoucherHash,
        Instant registeredAt,
        boolean idempotentReplay
) {
    public static CbdcOfflineDeviceRegistrationResult from(CbdcOfflineDevice d, boolean replay) {
        return new CbdcOfflineDeviceRegistrationResult(
                d.getDeviceId(),
                d.getWalletId(),
                d.getLastNonce(),
                d.getLastVoucherHash(),
                d.getRegisteredAt(),
                replay
        );
    }

    public CbdcOfflineDeviceRegistrationResult asReplay() {
        return new CbdcOfflineDeviceRegistrationResult(
                deviceId, walletId, lastNonce, lastVoucherHash, registeredAt, true
        );
    }
}
