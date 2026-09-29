package com.enterprise.openfinance.consentauthorization.application;

import java.time.Duration;
import java.util.Objects;

/**
 * The lifetimes the embedded authorization-code service needs. The application layer owns this record, and the
 * configuration adapter builds it from the bound properties, so the service does not depend on infrastructure
 * (DDD principles section 3 rule 3).
 *
 * @param authorizationCodeTtl how long an issued authorization code can be redeemed
 * @param accessTokenTtl       lifetime reported in the token response
 */
public record PkceSettings(Duration authorizationCodeTtl, Duration accessTokenTtl) {

    public PkceSettings {
        Objects.requireNonNull(authorizationCodeTtl, "authorizationCodeTtl");
        Objects.requireNonNull(accessTokenTtl, "accessTokenTtl");
    }
}
