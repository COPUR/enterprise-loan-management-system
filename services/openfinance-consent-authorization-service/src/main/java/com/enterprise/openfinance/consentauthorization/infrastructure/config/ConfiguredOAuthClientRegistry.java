package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import com.enterprise.openfinance.consentauthorization.domain.model.RegisteredOAuthClient;
import com.enterprise.openfinance.consentauthorization.domain.port.out.OAuthClientRegistry;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;

/**
 * Client registry built once from {@code openfinance.security.oauth2.clients}. Invalid or duplicate
 * registrations fail startup instead of being silently merged.
 */
@Component
public class ConfiguredOAuthClientRegistry implements OAuthClientRegistry {

    private final Map<String, RegisteredOAuthClient> clientsById;

    public ConfiguredOAuthClientRegistry(OAuth2PkceProperties properties) {
        Map<String, RegisteredOAuthClient> clients = new LinkedHashMap<>();
        for (OAuth2PkceProperties.Client configured : properties.getClients()) {
            RegisteredOAuthClient client = new RegisteredOAuthClient(
                    configured.getClientId(),
                    configured.getParticipantId(),
                    configured.getRedirectUris() == null ? null : new LinkedHashSet<>(configured.getRedirectUris()));
            if (clients.putIfAbsent(client.clientId(), client) != null) {
                throw new IllegalStateException("OAuth client '" + client.clientId() + "' is registered more than once");
            }
        }
        this.clientsById = Map.copyOf(clients);
    }

    @Override
    public Optional<RegisteredOAuthClient> findByClientId(String clientId) {
        if (clientId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(clientsById.get(clientId));
    }
}
