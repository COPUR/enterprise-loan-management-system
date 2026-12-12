package com.amanahfi.cbdc.journeys.domain.model;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;

/**
 * Hardware/SIM/card secure-element binding for a Digital Dirham wallet's offline payments (CB-06 / ELMS-25),
 * tracking the ECDSA public key and strictly monotonic hash-chained counter nonce.
 */
public class CbdcOfflineDevice {

    public static final String GENESIS_HASH = "GENESIS";

    private final String deviceId;
    private final String walletId;
    private final String publicKeyBase64;
    private long lastNonce;
    private String lastVoucherHash;
    private final Instant registeredAt;
    private final Long version;

    public CbdcOfflineDevice(
            String deviceId,
            String walletId,
            String publicKeyBase64,
            long lastNonce,
            String lastVoucherHash,
            Instant registeredAt,
            Long version
    ) {
        this.deviceId = deviceId;
        this.walletId = walletId;
        this.publicKeyBase64 = publicKeyBase64;
        this.lastNonce = lastNonce;
        this.lastVoucherHash = lastVoucherHash;
        this.registeredAt = registeredAt;
        this.version = version;
    }

    public static CbdcOfflineDevice register(
            String deviceId,
            String walletId,
            String publicKeyBase64,
            Instant registeredAt
    ) {
        if (deviceId == null || deviceId.isBlank() || deviceId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "deviceId is required (max 128 chars)");
        }
        if (walletId == null || walletId.isBlank() || walletId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "walletId is required (max 128 chars)");
        }
        if (publicKeyBase64 == null || publicKeyBase64.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_public_key", "publicKeyBase64 is required");
        }
        String normPub = publicKeyBase64.trim();
        parseEcPublicKey(normPub);
        return new CbdcOfflineDevice(
                deviceId.trim(),
                walletId.trim(),
                normPub,
                0L,
                GENESIS_HASH,
                registeredAt,
                null
        );
    }

    public static PublicKey parseEcPublicKey(String publicKeyBase64) {
        try {
            byte[] der = Base64.getDecoder().decode(publicKeyBase64.trim());
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception ex) {
            throw new CbdcJourneyException(400, "invalid_public_key", "Invalid X.509 EC publicKeyBase64");
        }
    }

    /**
     * Advances the device's monotonic nonce and hash chain or rejects duplicate/stale nonces as double-spend.
     */
    public void acceptNextNonce(long counterNonce, String voucherHash) {
        acceptNextNonce(counterNonce, this.lastVoucherHash, voucherHash);
    }

    public void acceptNextNonce(long counterNonce, String prevVoucherHash, String voucherHash) {
        if (counterNonce <= this.lastNonce) {
            throw new CbdcJourneyDeniedException(409, "offline_double_spend_detected",
                    "Duplicate or stale offline nonce " + counterNonce + " for device " + deviceId
                            + " (lastNonce=" + this.lastNonce + ")");
        }
        if (counterNonce != this.lastNonce + 1 || !this.lastVoucherHash.equals(prevVoucherHash)) {
            throw new CbdcJourneyDeniedException(409, "offline_double_spend_detected",
                    "Offline voucher hash-chain/nonce mismatch for device " + deviceId
                            + " (expectedNonce=" + (this.lastNonce + 1) + ", got=" + counterNonce + ")");
        }
        if (voucherHash == null || voucherHash.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "voucherHash is required");
        }
        this.lastNonce = counterNonce;
        this.lastVoucherHash = voucherHash;
    }

    public String getDeviceId() { return deviceId; }
    public String getWalletId() { return walletId; }
    public String getPublicKeyBase64() { return publicKeyBase64; }
    public long getLastNonce() { return lastNonce; }
    public String getLastVoucherHash() { return lastVoucherHash; }
    public Instant getRegisteredAt() { return registeredAt; }
    public Long getVersion() { return version; }
}
