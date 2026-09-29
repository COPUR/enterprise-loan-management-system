package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Set;

/**
 * Access rules for the FAPI resource server that protects {@code /open-finance/**}.
 * <p>
 * The scope, claim names, first-party clients and SCA {@code acr} values are deployment configuration because
 * the governing documents mandate the checks without naming the values. {@link SecurityConfigurationGuard}
 * rejects missing or placeholder values; if either set is empty anyway, authorizing and listing consents is
 * denied for every caller.
 *
 * @param requiredScope        OAuth scope every consent API call must carry (checked as {@code SCOPE_<value>})
 * @param customerIdClaim      access-token claim that identifies the PSU
 * @param participantIdClaim   access-token claim that identifies the calling TPP client
 * @param firstPartyClientIds  client ids of the bank's own consent channels
 * @param authorizeRequiredAcr {@code acr} values that prove strong customer authentication; authorizing a
 *                             consent requires one of them
 * @param dpopProofAlgorithms  JWS algorithms accepted for DPoP proofs and advertised as {@code algs}; FAPI 2.0
 *                             PS256 and ES256 unless changed for a controlled client migration (RSA and EC only)
 */
@Validated
@ConfigurationProperties(prefix = "openfinance.security.resource-server")
public record ResourceServerAccessProperties(
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9:._-]{1,80}$") String requiredScope,
        @DefaultValue("sub") @NotBlank String customerIdClaim,
        @DefaultValue("azp") @NotBlank String participantIdClaim,
        @DefaultValue Set<String> firstPartyClientIds,
        @DefaultValue Set<String> authorizeRequiredAcr,
        @DefaultValue({"PS256", "ES256"}) List<String> dpopProofAlgorithms
) {

    public ResourceServerAccessProperties {
        firstPartyClientIds = Set.copyOf(firstPartyClientIds);
        authorizeRequiredAcr = Set.copyOf(authorizeRequiredAcr);
        dpopProofAlgorithms = List.copyOf(dpopProofAlgorithms);
    }

    public String requiredAuthority() {
        return "SCOPE_" + requiredScope;
    }
}
