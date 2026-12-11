package com.amanahfi.cbdc.journeys.domain.model;

import java.util.regex.Pattern;

/**
 * Validates a P2P transferId before any money moves: it becomes part of the status URI, the
 * ledger and the outbox, so only URL-safe, whitespace-free identifiers (3..128 chars) are accepted.
 */
public final class CbdcTransferIdPolicy {

    private static final Pattern ALLOWED = Pattern.compile("^[A-Za-z0-9._~:@-]{3,128}$");

    private CbdcTransferIdPolicy() {
    }

    public static String normalize(String transferId) {
        String trimmed = transferId == null ? "" : transferId.strip();
        if (!ALLOWED.matcher(trimmed).matches()) {
            throw new CbdcJourneyException(400, "invalid_transfer_id",
                    "transferId must be 3-128 URL-safe characters [A-Za-z0-9._~:@-] without whitespace");
        }
        return trimmed;
    }
}
