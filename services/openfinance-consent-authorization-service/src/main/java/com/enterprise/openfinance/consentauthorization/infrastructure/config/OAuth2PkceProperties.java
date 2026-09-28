package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import jakarta.validation.constraints.AssertTrue;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings of the embedded authorization-code/PKCE endpoints ({@code /oauth2/authorize}, {@code /oauth2/token}).
 * <p>
 * The Keycloak FAPI realm is the production authorization server, so the embedded endpoints are disabled unless
 * {@code embedded-authorization-server-enabled} is set under an approved ADR-015 exception (sandbox or
 * conformance). Only clients listed in {@code clients} can obtain codes.
 */
@Validated
@ConfigurationProperties(prefix = "openfinance.security.oauth2")
public class OAuth2PkceProperties {

    /**
     * FAPI 2.0 upper bound for the authorization-code lifetime.
     */
    static final Duration MAX_AUTHORIZATION_CODE_TTL = Duration.ofSeconds(60);

    private boolean embeddedAuthorizationServerEnabled = false;
    private Duration authorizationCodeTtl = MAX_AUTHORIZATION_CODE_TTL;
    private Duration accessTokenTtl = Duration.ofMinutes(15);
    private Duration refreshTokenTtl = Duration.ofHours(12);
    private List<Client> clients = new ArrayList<>();

    @AssertTrue(message = "openfinance.security.oauth2.authorization-code-ttl must be positive and at most PT60S")
    public boolean isAuthorizationCodeTtlWithinLimit() {
        return authorizationCodeTtl != null
                && authorizationCodeTtl.isPositive()
                && authorizationCodeTtl.compareTo(MAX_AUTHORIZATION_CODE_TTL) <= 0;
    }

    public boolean isEmbeddedAuthorizationServerEnabled() {
        return embeddedAuthorizationServerEnabled;
    }

    public void setEmbeddedAuthorizationServerEnabled(boolean embeddedAuthorizationServerEnabled) {
        this.embeddedAuthorizationServerEnabled = embeddedAuthorizationServerEnabled;
    }

    public Duration getAuthorizationCodeTtl() {
        return authorizationCodeTtl;
    }

    public void setAuthorizationCodeTtl(Duration authorizationCodeTtl) {
        this.authorizationCodeTtl = authorizationCodeTtl;
    }

    public Duration getAccessTokenTtl() {
        return accessTokenTtl;
    }

    public void setAccessTokenTtl(Duration accessTokenTtl) {
        this.accessTokenTtl = accessTokenTtl;
    }

    public Duration getRefreshTokenTtl() {
        return refreshTokenTtl;
    }

    public void setRefreshTokenTtl(Duration refreshTokenTtl) {
        this.refreshTokenTtl = refreshTokenTtl;
    }

    public List<Client> getClients() {
        return clients;
    }

    public void setClients(List<Client> clients) {
        this.clients = clients;
    }

    /**
     * A registered OAuth client: the TPP participant it acts for and its exact redirect URIs.
     */
    public static class Client {

        private String clientId;
        private String participantId;
        private List<String> redirectUris = new ArrayList<>();

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public List<String> getRedirectUris() {
            return redirectUris;
        }

        public void setRedirectUris(List<String> redirectUris) {
            this.redirectUris = redirectUris;
        }
    }
}
