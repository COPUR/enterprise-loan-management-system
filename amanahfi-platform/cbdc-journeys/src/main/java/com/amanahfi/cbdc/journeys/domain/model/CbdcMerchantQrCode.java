package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Unified Digital Dirham merchant QR code supporting both IN_STORE POS and ONLINE checkout rails
 * (journey CB-05 / ELMS-24), with deterministic TLV encoding and SHA-256 payload integrity trailer.
 */
public class CbdcMerchantQrCode {

    private static final String FORMAT_VERSION = "01";
    private static final String SCHEME_AID = "ae.amanahfi.cbdc";

    public enum Channel {
        IN_STORE,
        ONLINE
    }

    public enum QrType {
        DYNAMIC,
        STATIC
    }

    public enum Status {
        OPEN,
        SETTLED
    }

    public record ParsedPayload(
            String qrId,
            String merchantWalletId,
            String merchantId,
            Channel channel,
            QrType qrType,
            BigInteger amountMinor,
            String currency,
            Instant expiresAt
    ) {
    }

    private final String qrId;
    private final String merchantWalletId;
    private final String merchantId;
    private final Channel channel;
    private final QrType qrType;
    private final BigInteger amountMinor;
    private final String currency;
    private final String qrPayload;
    private Status status;
    private final Instant createdAt;
    private final Instant expiresAt;
    private final Long version;

    public CbdcMerchantQrCode(
            String qrId,
            String merchantWalletId,
            String merchantId,
            Channel channel,
            QrType qrType,
            BigInteger amountMinor,
            String currency,
            String qrPayload,
            Status status,
            Instant createdAt,
            Instant expiresAt,
            Long version
    ) {
        this.qrId = qrId;
        this.merchantWalletId = merchantWalletId;
        this.merchantId = merchantId;
        this.channel = channel;
        this.qrType = qrType;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.qrPayload = qrPayload;
        this.status = status;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.version = version;
    }

    public static CbdcMerchantQrCode issue(
            String qrId,
            String merchantWalletId,
            String merchantId,
            Channel channel,
            QrType qrType,
            BigInteger amountMinor,
            String currency,
            Instant createdAt,
            Instant expiresAt
    ) {
        if (qrId == null || qrId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request", "qrId is required");
        }
        if (merchantWalletId == null || merchantWalletId.isBlank() || merchantWalletId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "merchantWalletId is required (max 128 chars)");
        }
        if (merchantId == null || merchantId.isBlank() || merchantId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "merchantId is required (max 128 chars)");
        }
        if (channel == null || qrType == null) {
            throw new CbdcJourneyException(400, "invalid_request", "channel and qrType are required");
        }
        if (currency == null || !currency.trim().matches("^[A-Za-z]{3}$")) {
            throw new CbdcJourneyException(400, "invalid_request", "currency must be an ISO-4217 3-letter code");
        }
        if (createdAt == null || expiresAt == null || !expiresAt.isAfter(createdAt)) {
            throw new CbdcJourneyException(400, "invalid_request", "expiresAt must be after createdAt");
        }
        if (qrType == QrType.DYNAMIC && (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0)) {
            throw new CbdcJourneyException(400, "invalid_amount", "amountMinor must be positive for DYNAMIC merchant QR");
        }
        if (qrType == QrType.STATIC && amountMinor != null && amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "amountMinor must be positive when provided");
        }

        String normQrId = qrId.trim();
        String normWalletId = merchantWalletId.trim();
        String normMerchantId = merchantId.trim();
        String normCurr = currency.trim().toUpperCase();
        Instant normExp = Instant.ofEpochSecond(expiresAt.getEpochSecond());

        String merchantInfo = tlv("00", SCHEME_AID)
                + tlv("01", channel.name())
                + tlv("02", normQrId)
                + tlv("03", normWalletId)
                + tlv("04", normMerchantId)
                + tlv("05", String.valueOf(normExp.getEpochSecond()));

        StringBuilder body = new StringBuilder();
        body.append(tlv("00", FORMAT_VERSION));
        body.append(tlv("01", qrType == QrType.DYNAMIC ? "12" : "11"));
        body.append(tlv("26", merchantInfo));
        body.append(tlv("53", normCurr));
        if (amountMinor != null) {
            body.append(tlv("54", amountMinor.toString()));
        }
        String unsignedPrefix = body + "63008";
        String payload = unsignedPrefix + checksum8(unsignedPrefix);

        return new CbdcMerchantQrCode(
                normQrId,
                normWalletId,
                normMerchantId,
                channel,
                qrType,
                amountMinor,
                normCurr,
                payload,
                Status.OPEN,
                createdAt,
                normExp,
                null
        );
    }

    /**
     * Parses and verifies integrity of an encoded unified Digital Dirham merchant QR payload.
     */
    public static ParsedPayload parseAndVerify(String qrPayload) {
        if (qrPayload == null || qrPayload.isBlank() || qrPayload.length() < 26 || qrPayload.length() > 2048) {
            throw new CbdcJourneyException(400, "invalid_qr_payload", "Merchant QR payload is malformed");
        }
        try {
            int trailerIdx = qrPayload.length() - 13;
            if (!qrPayload.regionMatches(trailerIdx, "63008", 0, 5)) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Merchant QR payload checksum trailer is missing");
            }
            Map<String, String> root = parseTlvs(qrPayload);
            String providedChecksum = root.get("63");
            if (providedChecksum == null || !providedChecksum.equals(qrPayload.substring(trailerIdx + 5))) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Merchant QR payload checksum is missing");
            }
            String expectedChecksum = checksum8(qrPayload.substring(0, trailerIdx + 5));
            if (!MessageDigest.isEqual(
                    expectedChecksum.getBytes(StandardCharsets.UTF_8),
                    providedChecksum.getBytes(StandardCharsets.UTF_8))) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Merchant QR payload integrity check failed");
            }
            if (!FORMAT_VERSION.equals(root.get("00"))) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Unsupported merchant QR format version");
            }
            QrType qrType = switch (String.valueOf(root.get("01"))) {
                case "12" -> QrType.DYNAMIC;
                case "11" -> QrType.STATIC;
                default -> throw new CbdcJourneyException(400, "invalid_qr_payload", "Unsupported QR initiation method");
            };
            String rawMerchantInfo = root.get("26");
            if (rawMerchantInfo == null) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Merchant QR scheme block is missing");
            }
            Map<String, String> merchantInfo = parseTlvs(rawMerchantInfo);
            if (!SCHEME_AID.equals(merchantInfo.get("00"))) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Unsupported merchant QR scheme AID");
            }
            Channel channel = Channel.valueOf(requireNonBlank(merchantInfo.get("01"), "channel"));
            String qrId = requireNonBlank(merchantInfo.get("02"), "qrId");
            String merchantWalletId = requireNonBlank(merchantInfo.get("03"), "merchantWalletId");
            String merchantId = requireNonBlank(merchantInfo.get("04"), "merchantId");
            Instant expiresAt = Instant.ofEpochSecond(Long.parseLong(requireNonBlank(merchantInfo.get("05"), "expiresAt")));
            String currency = requireNonBlank(root.get("53"), "currency");
            BigInteger amountMinor = root.containsKey("54") ? new BigInteger(root.get("54")) : null;

            return new ParsedPayload(qrId, merchantWalletId, merchantId, channel, qrType, amountMinor, currency, expiresAt);
        } catch (CbdcJourneyException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CbdcJourneyException(400, "invalid_qr_payload", "Merchant QR payload could not be decoded");
        }
    }

    /**
     * Validates QR status, expiry, currency, and requested/encoded amount and returns the payable minor amount.
     */
    public BigInteger resolveAndValidatePayable(BigInteger requestedAmountMinor, String requestedCurrency, Instant now) {
        if (status == Status.SETTLED) {
            throw new CbdcJourneyException(409, "qr_already_settled",
                    "Dynamic merchant QR code is already settled: " + qrId);
        }
        if (now == null || !now.isBefore(expiresAt)) {
            throw new CbdcJourneyDeniedException(422, "qr_expired",
                    "Merchant QR code expired at " + expiresAt + ": " + qrId);
        }
        if (requestedCurrency == null || !currency.equalsIgnoreCase(requestedCurrency.trim())) {
            throw new CbdcJourneyDeniedException(422, "currency_mismatch",
                    "Payment currency must match merchant QR currency " + currency);
        }
        if (qrType == QrType.DYNAMIC) {
            if (requestedAmountMinor != null && requestedAmountMinor.compareTo(amountMinor) != 0) {
                throw new CbdcJourneyDeniedException(422, "qr_amount_mismatch",
                        "Requested amountMinor " + requestedAmountMinor + " differs from dynamic QR amount " + amountMinor);
            }
            return amountMinor;
        }
        BigInteger resolved = requestedAmountMinor != null ? requestedAmountMinor : amountMinor;
        if (resolved == null || resolved.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "amountMinor is required for STATIC merchant QR");
        }
        if (amountMinor != null && requestedAmountMinor != null && requestedAmountMinor.compareTo(amountMinor) != 0) {
            throw new CbdcJourneyDeniedException(422, "qr_amount_mismatch",
                    "Requested amountMinor " + requestedAmountMinor + " differs from QR amount " + amountMinor);
        }
        return resolved;
    }

    /**
     * Marks a dynamic QR settled after payment; static QRs remain OPEN for subsequent checkouts.
     */
    public void markSettled() {
        if (qrType == QrType.DYNAMIC) {
            this.status = Status.SETTLED;
        }
    }

    public String getQrId() { return qrId; }
    public String getMerchantWalletId() { return merchantWalletId; }
    public String getMerchantId() { return merchantId; }
    public Channel getChannel() { return channel; }
    public QrType getQrType() { return qrType; }
    public BigInteger getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public String getQrPayload() { return qrPayload; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Long getVersion() { return version; }

    private static String tlv(String tag, String value) {
        if (value.length() > 999) {
            throw new CbdcJourneyException(400, "invalid_request", "QR field length exceeds TLV limit");
        }
        return tag + String.format("%03d", value.length()) + value;
    }

    private static Map<String, String> parseTlvs(String input) {
        Map<String, String> map = new LinkedHashMap<>();
        int idx = 0;
        while (idx < input.length()) {
            if (idx + 5 > input.length()) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Truncated TLV header");
            }
            String tag = input.substring(idx, idx + 2);
            int len;
            try {
                len = Integer.parseInt(input.substring(idx + 2, idx + 5));
            } catch (NumberFormatException ex) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Invalid TLV length");
            }
            int valStart = idx + 5;
            int valEnd = valStart + len;
            if (len < 0 || valEnd > input.length()) {
                throw new CbdcJourneyException(400, "invalid_qr_payload", "Invalid TLV length");
            }
            map.put(tag, input.substring(valStart, valEnd));
            idx = valEnd;
        }
        return map;
    }

    private static String requireNonBlank(String val, String field) {
        if (val == null || val.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_qr_payload", "Missing QR field: " + field);
        }
        return val;
    }

    private static String checksum8(String data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 8);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
