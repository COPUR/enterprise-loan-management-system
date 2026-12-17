package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineDevice;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "cbdc_offline_devices")
public class CbdcOfflineDeviceEntity {

    @Id
    @Column(name = "device_id", length = 128)
    private String deviceId;

    @Column(name = "wallet_id", nullable = false, unique = true, length = 128)
    private String walletId;

    @Column(name = "public_key_b64", nullable = false, columnDefinition = "TEXT")
    private String publicKeyBase64;

    @Column(name = "last_nonce", nullable = false)
    private long lastNonce;

    @Column(name = "last_voucher_hash", nullable = false, length = 64)
    private String lastVoucherHash;

    @Column(name = "registered_at", nullable = false)
    private Instant registeredAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static CbdcOfflineDeviceEntity fromDomain(CbdcOfflineDevice d) {
        CbdcOfflineDeviceEntity e = new CbdcOfflineDeviceEntity();
        e.deviceId = d.getDeviceId();
        e.walletId = d.getWalletId();
        e.publicKeyBase64 = d.getPublicKeyBase64();
        e.lastNonce = d.getLastNonce();
        e.lastVoucherHash = d.getLastVoucherHash();
        e.registeredAt = d.getRegisteredAt();
        e.version = d.getVersion();
        return e;
    }

    public CbdcOfflineDevice toDomain() {
        return new CbdcOfflineDevice(
                deviceId,
                walletId,
                publicKeyBase64,
                lastNonce,
                lastVoucherHash,
                registeredAt,
                version
        );
    }
}
