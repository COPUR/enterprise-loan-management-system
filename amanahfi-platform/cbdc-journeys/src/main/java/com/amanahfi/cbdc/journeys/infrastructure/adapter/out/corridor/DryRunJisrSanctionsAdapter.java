package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.corridor;

import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJisrSanctionsPort;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcJisrProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class DryRunJisrSanctionsAdapter implements CbdcJisrSanctionsPort {

    private final CbdcJisrProperties properties;

    public DryRunJisrSanctionsAdapter(CbdcJisrProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean isSanctioned(String counterpartyCbCode, String counterpartyWalletRef) {
        if (properties.getSanctionedParticipants().isEmpty()) {
            return false;
        }
        String cbNormalized = normalize(counterpartyCbCode);
        String refNormalized = normalize(counterpartyWalletRef);
        for (String blocked : properties.getSanctionedParticipants()) {
            String candidate = normalize(blocked);
            if (!candidate.isEmpty() && (candidate.equals(cbNormalized) || candidate.equals(refNormalized))) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }
}
