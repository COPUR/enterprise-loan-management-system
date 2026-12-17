package com.amanahfi.cbdc.journeys.domain.port.out;

/**
 * Compliance sanctions screening port isolated from upstream watchlist feeds.
 */
public interface CbdcJisrSanctionsPort {

    boolean isSanctioned(String counterpartyCbCode, String counterpartyWalletRef);
}
