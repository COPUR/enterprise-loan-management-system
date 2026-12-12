package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;

/**
 * Signed offline CBDC payment voucher issued by a device secure element and reconciled later online (CB-06).
 */
public record CbdcOfflineVoucher(
        String voucherId,
        String payerWalletId,
        String payeeWalletId,
        String deviceId,
        long counterNonce,
        BigInteger amountMinor,
        String currency,
        String prevVoucherHash,
        String signatureBase64,
        Instant issuedAt
) {

    public static String canonicalSigningPayload(
            String voucherId,
            String payerWalletId,
            String payeeWalletId,
            String deviceId,
            long counterNonce,
            BigInteger amountMinor,
            String currency,
            String prevVoucherHash,
            Instant issuedAt
    ) {
        return String.join("|",
                safeTrim(voucherId),
                safeTrim(payerWalletId),
                safeTrim(payeeWalletId),
                safeTrim(deviceId),
                String.valueOf(counterNonce),
                amountMinor == null ? "" : amountMinor.toString(),
                currency == null ? "" : currency.trim().toUpperCase(),
                safeTrim(prevVoucherHash),
                issuedAt == null ? "" : issuedAt.toString()
        );
    }

    public String voucherHash() {
        return CbdcTraceparentSupport.sha256Hex(canonicalSigningPayload(
                voucherId, payerWalletId, payeeWalletId, deviceId, counterNonce,
                amountMinor, currency, prevVoucherHash, issuedAt) + "|" + safeTrim(signatureBase64));
    }

    public void verifySignature(CbdcOfflineDevice device) {
        if (device == null
                || !device.getDeviceId().equals(safeTrim(deviceId))
                || !device.getWalletId().equals(safeTrim(payerWalletId))) {
            throw new CbdcJourneyException(400, "invalid_offline_signature",
                    "Offline voucher device/wallet binding mismatch");
        }
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0 || counterNonce < 1) {
            throw new CbdcJourneyException(400, "invalid_request", "Voucher amountMinor and counterNonce must be positive");
        }
        if (signatureBase64 == null || signatureBase64.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_offline_signature", "signatureBase64 is required");
        }
        try {
            PublicKey publicKey = CbdcOfflineDevice.parseEcPublicKey(device.getPublicKeyBase64());
            byte[] sigBytes = Base64.getDecoder().decode(signatureBase64.trim());
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(publicKey);
            verifier.update(canonicalSigningPayload(
                    voucherId, payerWalletId, payeeWalletId, deviceId, counterNonce,
                    amountMinor, currency, prevVoucherHash, issuedAt).getBytes(StandardCharsets.UTF_8));
            if (!verifier.verify(sigBytes)) {
                throw new CbdcJourneyException(400, "invalid_offline_signature",
                        "Offline voucher ECDSA signature verification failed");
            }
        } catch (CbdcJourneyException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CbdcJourneyException(400, "invalid_offline_signature",
                    "Offline voucher ECDSA signature verification failed");
        }
    }

    private static String safeTrim(String raw) {
        return raw == null ? "" : raw.trim();
    }
}
