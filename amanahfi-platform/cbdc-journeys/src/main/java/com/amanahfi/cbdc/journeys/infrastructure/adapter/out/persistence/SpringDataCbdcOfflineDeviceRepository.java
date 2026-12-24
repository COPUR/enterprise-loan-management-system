package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SpringDataCbdcOfflineDeviceRepository extends JpaRepository<CbdcOfflineDeviceEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from CbdcOfflineDeviceEntity d where d.deviceId = :deviceId")
    Optional<CbdcOfflineDeviceEntity> findByDeviceIdForUpdate(@Param("deviceId") String deviceId);

    Optional<CbdcOfflineDeviceEntity> findByWalletId(String walletId);
}
