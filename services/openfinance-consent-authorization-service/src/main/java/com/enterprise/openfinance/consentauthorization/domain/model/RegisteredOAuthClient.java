package com.enterprise.openfinance.consentauthorization.domain.model;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;

/**
 * An OAuth client registered for the TPP participant it acts for, with the redirect URIs it may use.
 * <p>
 * Redirect URIs are compared by exact string equality (OAuth 2.1 and FAPI 2.0): no normalisation, prefix,
 * case-insensitive or trailing-slash matching.
 */
public record RegisteredOAuthClient(String clientId, String participantId, Set<String> redirectUris) {

    public RegisteredOAuthClient {
        if (isBlank(clientId)) {
            throw new IllegalArgumentException("clientId is required");
        }
        if (isBlank(participantId)) {
            throw new IllegalArgumentException("participantId is required");
        }
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new IllegalArgumentException("at least one redirect URI is required");
        }
        redirectUris.forEach(RegisteredOAuthClient::requireAbsoluteWithoutFragment);
        redirectUris = Set.copyOf(redirectUris);
    }

    public boolean allowsRedirectUri(String candidate) {
        return candidate != null && redirectUris.contains(candidate);
    }

    private static void requireAbsoluteWithoutFragment(String redirectUri) {
        if (isBlank(redirectUri)) {
            throw new IllegalArgumentException("redirect URI must not be blank");
        }
        URI uri;
        try {
            uri = new URI(redirectUri);
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("redirect URI must be a valid URI");
        }
        if (!uri.isAbsolute()) {
            throw new IllegalArgumentException("redirect URI must be absolute");
        }
        if (uri.getRawFragment() != null) {
            throw new IllegalArgumentException("redirect URI must not contain a fragment");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
