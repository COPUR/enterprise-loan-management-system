package com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class ConsentResponseTest {

    private static final Instant CREATED_AT = Instant.parse("2026-02-09T10:00:00Z");
    private static final Instant EXPIRES_AT = CREATED_AT.plusSeconds(3600);

    @Test
    void derivesExpiredStatusWithoutMutatingTheConsent() {
        Consent consent = Consent.restore("CONSENT-RESP-1", "CUST-1", "TPP-1", Set.of("READACCOUNTS"), "PFM",
                CREATED_AT, EXPIRES_AT, ConsentStatus.AUTHORIZED, CREATED_AT.plusSeconds(5), null, null);

        ConsentResponse beforeExpiry = ConsentResponse.from(consent, EXPIRES_AT.minusSeconds(1));
        ConsentResponse afterExpiry = ConsentResponse.from(consent, EXPIRES_AT);

        assertThat(beforeExpiry.status()).isEqualTo(ConsentStatus.AUTHORIZED);
        assertThat(beforeExpiry.active()).isTrue();
        assertThat(afterExpiry.status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(afterExpiry.active()).isFalse();
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
    }
}
