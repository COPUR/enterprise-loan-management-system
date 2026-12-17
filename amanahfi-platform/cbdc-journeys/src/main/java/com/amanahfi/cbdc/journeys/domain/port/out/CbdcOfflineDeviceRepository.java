package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineDevice;

import java.util.Optional;

public interface CbdcOfflineDeviceRepository {
    CbdcOfflineDevice save(CbdcOfflineDevice device);
    Optional<CbdcOfflineDevice> findByDeviceId(String deviceId);
    Optional<CbdcOfflineDevice> findByDeviceIdForUpdate(String deviceId);
    Optional<CbdcOfflineDevice> findByWalletId(String walletId);
}
