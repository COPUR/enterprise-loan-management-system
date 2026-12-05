package com.amanahfi.payments.acceptance.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

public final class ConsentBuilder {

    public record ConsentFixture(
        String consentId,
        String subjectId,
        String scope,
        String status,
        Instant grantedAt,
        Instant expiresAt
    ) {
    }

    private String consentId = "mandate-cbdc-v01-01";
    private String subjectId = "u-100";
    private String scope = "cbdc:wallet:transact";
    private String status = "Authorised";
    private Clock clock = Clock.fixed(CbdcCucumberSpringConfiguration.FIXED_INSTANT, ZoneOffset.UTC);
    private long validDays = 90L;

    public static ConsentBuilder aConsent() {
        return new ConsentBuilder();
    }

    public ConsentBuilder consentId(String consentId) {
        this.consentId = Objects.requireNonNull(consentId);
        return this;
    }

    public ConsentBuilder subjectId(String subjectId) {
        this.subjectId = Objects.requireNonNull(subjectId);
        return this;
    }

    public ConsentBuilder scope(String scope) {
        this.scope = Objects.requireNonNull(scope);
        return this;
    }

    public ConsentBuilder status(String status) {
        this.status = Objects.requireNonNull(status);
        return this;
    }

    public ConsentBuilder clock(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
        return this;
    }

    public ConsentBuilder validForDays(long validDays) {
        this.validDays = validDays;
        return this;
    }

    public ConsentFixture build() {
        Instant now = clock.instant();
        return new ConsentFixture(
            consentId,
            subjectId,
            scope,
            status,
            now,
            now.plus(validDays, ChronoUnit.DAYS)
        );
    }
}
