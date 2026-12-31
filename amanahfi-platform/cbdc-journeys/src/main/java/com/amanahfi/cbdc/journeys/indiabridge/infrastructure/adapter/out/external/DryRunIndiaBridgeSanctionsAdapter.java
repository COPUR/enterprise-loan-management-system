package com.amanahfi.cbdc.journeys.indiabridge.infrastructure.adapter.out.external;

import com.amanahfi.cbdc.journeys.indiabridge.domain.port.out.CbdcIndiaBridgeSanctionsPort;
import com.amanahfi.cbdc.journeys.indiabridge.infrastructure.config.CbdcIndiaBridgeProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Deterministic off-bridge AML/sanctions screening adapter for UAE-India bilateral CBDC bridge PoC participants.
 */
@Component
public class DryRunIndiaBridgeSanctionsAdapter implements CbdcIndiaBridgeSanctionsPort {

    private final CbdcIndiaBridgeProperties properties;

    public DryRunIndiaBridgeSanctionsAdapter(CbdcIndiaBridgeProperties properties) {
        this.properties = properties;
    }

    @Override
    public ScreeningOutcome screen(String participantBankCode, String counterpartyDigitalRupeeRef) {
        Set<String> watchlist = properties.getSanctionedParticipants().stream()
                .filter(item -> item != null && !item.isBlank())
                .map(item -> item.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());

        String normBank = participantBankCode == null ? "" : participantBankCode.trim().toUpperCase(Locale.ROOT);
        String normWallet = counterpartyDigitalRupeeRef == null ? "" : counterpartyDigitalRupeeRef.trim().toUpperCase(Locale.ROOT);

        if (watchlist.contains(normBank)) {
            return new ScreeningOutcome(true, "WATCHLIST_PARTICIPANT:" + normBank);
        }
        if (watchlist.contains(normWallet)) {
            return new ScreeningOutcome(true, "WATCHLIST_WALLET:" + normWallet);
        }
        return new ScreeningOutcome(false, "CLEAR");
    }
}
