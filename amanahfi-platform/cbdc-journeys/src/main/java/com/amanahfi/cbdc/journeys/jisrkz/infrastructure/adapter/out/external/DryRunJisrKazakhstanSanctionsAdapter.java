package com.amanahfi.cbdc.journeys.jisrkz.infrastructure.adapter.out.external;

import com.amanahfi.cbdc.journeys.jisrkz.domain.port.out.CbdcJisrKazakhstanSanctionsPort;
import com.amanahfi.cbdc.journeys.jisrkz.infrastructure.config.CbdcJisrKazakhstanProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Deterministic off-bridge sanctions screening adapter for Jisr Kazakhstan corridor participants.
 */
@Component
public class DryRunJisrKazakhstanSanctionsAdapter implements CbdcJisrKazakhstanSanctionsPort {

    private final CbdcJisrKazakhstanProperties properties;

    public DryRunJisrKazakhstanSanctionsAdapter(CbdcJisrKazakhstanProperties properties) {
        this.properties = properties;
    }

    @Override
    public ScreeningOutcome screen(String participantBankCode, String counterpartyWalletRef) {
        Set<String> watchlist = properties.getSanctionedParticipants().stream()
                .filter(item -> item != null && !item.isBlank())
                .map(item -> item.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());

        String normBank = participantBankCode == null ? "" : participantBankCode.trim().toUpperCase(Locale.ROOT);
        String normWallet = counterpartyWalletRef == null ? "" : counterpartyWalletRef.trim().toUpperCase(Locale.ROOT);

        if (watchlist.contains(normBank)) {
            return new ScreeningOutcome(true, "WATCHLIST_PARTICIPANT:" + normBank);
        }
        if (watchlist.contains(normWallet)) {
            return new ScreeningOutcome(true, "WATCHLIST_WALLET:" + normWallet);
        }
        return new ScreeningOutcome(false, "CLEAR");
    }
}
