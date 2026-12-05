package com.amanahfi.payments.acceptance.support;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AcceptanceSupportTest {

    @Test
    void validatesTypedParametersOutcomesAndBuildersWithFixedClock() {
        ParameterTypes types = new ParameterTypes();
        MoneyAmount amount = types.money("150.00 AED");
        assertThat(amount.decimalAmount()).isEqualTo("150.00");
        assertThat(amount.currency()).isEqualTo("AED");
        assertThatThrownBy(() -> MoneyAmount.parse("150.00"))
            .isInstanceOf(IllegalArgumentException.class);

        AcceptanceOutcome accepted = types.outcome("accepted");
        assertThat(accepted.matches(200)).isTrue();
        assertThat(accepted.matches(201)).isTrue();
        assertThat(accepted.matches(409)).isFalse();
        assertThat(types.outcome("rejected as a conflict").matches(409)).isTrue();
        assertThat(types.outcome("rejected").matches(422)).isTrue();
        assertThat(types.outcome("forbidden").matches(403)).isTrue();
        assertThat(types.outcome("unauthenticated").matches(401)).isTrue();
        assertThat(types.outcome("declined").matches(402)).isTrue();
        assertThatThrownBy(() -> AcceptanceOutcome.fromLabel("unknown"))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(types.entity("transfer")).isEqualTo("transfer");
        assertThat(types.role("customer")).isEqualTo("customer");
        assertThat(types.opens("has opened")).isEqualTo("has opened");
        assertThat(types.sends("sends")).isEqualTo("sends");
        assertThat(types.freezes("has frozen")).isEqualTo("has frozen");
        assertThat(types.mints("mints")).isEqualTo("mints");
        assertThat(types.authorises("authorises")).isEqualTo("authorises");
        assertThat(types.presence("an")).isEqualTo("an");
        assertThat(types.direction("debited")).isEqualTo("debited");

        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC);
        var consent = ConsentBuilder.aConsent()
            .clock(fixedClock)
            .consentId("C-V11-1")
            .subjectId("u-100")
            .scope("cbdc:wallet:read")
            .status("Authorised")
            .validForDays(90)
            .build();
        assertThat(consent.grantedAt()).isEqualTo(Instant.parse("2026-12-05T12:00:00Z"));
        assertThat(consent.expiresAt()).isEqualTo(Instant.parse("2027-03-05T12:00:00Z"));

        var wallet = WalletBuilder.aWallet()
            .clock(fixedClock)
            .walletId("W-TEST")
            .ownerId("u-100")
            .balance("250.00")
            .build();
        assertThat(wallet.getCreatedAt()).isEqualTo(Instant.parse("2026-12-05T12:00:00Z"));
    }
}
