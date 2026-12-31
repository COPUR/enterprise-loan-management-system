package com.amanahfi.cbdc.journeys.indiabridge.domain.port.out;

public interface CbdcIndiaBridgeSanctionsPort {

    record ScreeningOutcome(boolean hit, String reason) {
    }

    ScreeningOutcome screen(String participantBankCode, String counterpartyDigitalRupeeRef);
}
