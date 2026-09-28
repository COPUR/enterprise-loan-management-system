package com.enterprise.openfinance.consentauthorization.domain.port.out;

import com.enterprise.openfinance.consentauthorization.domain.model.RegisteredOAuthClient;

import java.util.Optional;

/**
 * OAuth clients the embedded authorization server may issue codes to. Clients and redirect URIs come from
 * trust-framework registration; an unknown client id has no registration.
 */
public interface OAuthClientRegistry {

    Optional<RegisteredOAuthClient> findByClientId(String clientId);
}
