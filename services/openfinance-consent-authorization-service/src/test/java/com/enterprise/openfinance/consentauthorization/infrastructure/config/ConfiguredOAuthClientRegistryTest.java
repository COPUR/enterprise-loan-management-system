package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import com.enterprise.openfinance.consentauthorization.domain.model.RegisteredOAuthClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class ConfiguredOAuthClientRegistryTest {

    @Test
    void findsConfiguredClientsByExactClientId() {
        OAuth2PkceProperties properties = new OAuth2PkceProperties();
        properties.setClients(List.of(
                client("mobile-app", "TPP-01", "https://tpp.example/callback"),
                client("web-app", "TPP-02", "https://web.tpp.example/cb")));

        ConfiguredOAuthClientRegistry registry = new ConfiguredOAuthClientRegistry(properties);

        assertThat(registry.findByClientId("mobile-app"))
                .map(RegisteredOAuthClient::participantId)
                .contains("TPP-01");
        assertThat(registry.findByClientId("web-app"))
                .map(registered -> registered.allowsRedirectUri("https://web.tpp.example/cb"))
                .contains(true);
        assertThat(registry.findByClientId("MOBILE-APP")).isEmpty();
        assertThat(registry.findByClientId("unknown")).isEmpty();
        assertThat(registry.findByClientId(null)).isEmpty();
    }

    @Test
    void isEmptyWhenNoClientIsConfigured() {
        ConfiguredOAuthClientRegistry registry = new ConfiguredOAuthClientRegistry(new OAuth2PkceProperties());

        assertThat(registry.findByClientId("mobile-app")).isEmpty();
    }

    @Test
    void failsFastOnDuplicateClientId() {
        OAuth2PkceProperties properties = new OAuth2PkceProperties();
        properties.setClients(List.of(
                client("mobile-app", "TPP-01", "https://tpp.example/callback"),
                client("mobile-app", "TPP-02", "https://other.example/callback")));

        assertThatThrownBy(() -> new ConfiguredOAuthClientRegistry(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mobile-app");
    }

    @Test
    void failsFastOnInvalidRegistration() {
        OAuth2PkceProperties properties = new OAuth2PkceProperties();
        properties.setClients(List.of(client("mobile-app", "TPP-01", "https://tpp.example/callback#fragment")));

        assertThatThrownBy(() -> new ConfiguredOAuthClientRegistry(properties))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("redirect URI");
    }

    private static OAuth2PkceProperties.Client client(String clientId, String participantId, String redirectUri) {
        OAuth2PkceProperties.Client client = new OAuth2PkceProperties.Client();
        client.setClientId(clientId);
        client.setParticipantId(participantId);
        client.setRedirectUris(List.of(redirectUri));
        return client;
    }
}
