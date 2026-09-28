package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.util.Set;

/**
 * Access rules for the FAPI resource server that protects {@code /open-finance/**}.
 * <p>
 * The scope and claim names are deployment configuration because the governing documents mandate scope
 * checks without naming the scope. {@link SecurityConfigurationGuard} rejects missing or placeholder values.
 *
 * @param requiredScope        OAuth scope every consent API call must carry (checked as {@code SCOPE_<value>})
 * @param customerIdClaim      access-token claim that identifies the PSU
 * @param participantIdClaim   access-token claim that identifies the calling TPP client
 * @param firstPartyClientIds  client ids of the bank's own consent channels
 */
@Validated
@ConfigurationProperties(prefix = "openfinance.security.resource-server")
public record ResourceServerAccessProperties(
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9:._-]{1,80}$") String requiredScope,
        @DefaultValue("sub") @NotBlank String customerIdClaim,
        @DefaultValue("azp") @NotBlank String participantIdClaim,
        @DefaultValue Set<String> firstPartyClientIds
) {

    public ResourceServerAccessProperties {
        firstPartyClientIds = Set.copyOf(firstPartyClientIds);
    }

    public String requiredAuthority() {
        return "SCOPE_" + requiredScope;
    }
}
