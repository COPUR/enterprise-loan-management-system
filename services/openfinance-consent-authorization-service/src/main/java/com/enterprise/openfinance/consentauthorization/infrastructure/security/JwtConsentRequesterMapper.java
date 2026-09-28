package com.enterprise.openfinance.consentauthorization.infrastructure.security;

import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.ResourceServerAccessProperties;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Translates a validated access token into the domain's {@link ConsentRequester}.
 * <p>
 * The customer and participant come from the configured claims (default {@code sub} and {@code azp}). The caller
 * is a first-party channel only when its participant is in the configured first-party client list, and it has
 * strong customer authentication only when the token's {@code acr} is one of the configured SCA values. Empty
 * lists grant neither, so authorizing and listing consents fail closed.
 */
@Component
public class JwtConsentRequesterMapper {

    static final String ACR_CLAIM = "acr";

    private final ResourceServerAccessProperties properties;

    public JwtConsentRequesterMapper(ResourceServerAccessProperties properties) {
        this.properties = properties;
    }

    /**
     * An absent principal maps to a requester without identity, which the consent rules deny everywhere.
     */
    public ConsentRequester toRequester(Jwt jwt) {
        if (jwt == null) {
            return new ConsentRequester(null, null, false, false);
        }
        String participantId = jwt.getClaimAsString(properties.participantIdClaim());
        String acr = jwt.getClaimAsString(ACR_CLAIM);
        return new ConsentRequester(
                jwt.getClaimAsString(properties.customerIdClaim()),
                participantId,
                participantId != null && properties.firstPartyClientIds().contains(participantId),
                acr != null && properties.authorizeRequiredAcr().contains(acr));
    }
}
