package com.amanahfi.cbdc.journeys.jisrkz.domain.port.out;

/**
 * Outbound hexagonal port for off-bridge AML/CTF/sanctions screening on Jisr Kazakhstan corridor participants.
 */
public interface CbdcJisrKazakhstanSanctionsPort {

    record ScreeningOutcome(boolean hit, String reason) {
    }

    ScreeningOutcome screen(String participantBankCode, String counterpartyWalletRef);
}
