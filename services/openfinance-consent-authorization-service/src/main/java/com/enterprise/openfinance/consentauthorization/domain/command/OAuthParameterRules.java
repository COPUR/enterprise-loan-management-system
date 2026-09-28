package com.enterprise.openfinance.consentauthorization.domain.command;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * Shape and size rules shared by the authorization and token requests, bounded by the
 * {@code authorization_code_grants} columns so a value can never reach a database limit. Messages never echo the
 * rejected value.
 */
final class OAuthParameterRules {

    /** RFC 6749 client_id characters without space (VSCHAR minus SP), {@code client_id VARCHAR(120)}. */
    private static final Pattern CLIENT_ID = Pattern.compile("^[\\x21-\\x7E]{1,120}$");
    /** {@code redirect_uri VARCHAR(1000)}. */
    private static final int MAX_REDIRECT_URI_LENGTH = 1000;

    private OAuthParameterRules() {
    }

    static void requireClientId(String clientId) {
        requirePresent(clientId, "client_id");
        if (!CLIENT_ID.matcher(clientId).matches()) {
            throw new IllegalArgumentException("client_id must be 1-120 visible ASCII characters");
        }
    }

    /**
     * An absolute {@code https} URI with a host and no fragment (RFC 6749 section 3.1.2). The registry then
     * requires an exact match; this check only keeps malformed values away from it and from the database.
     */
    static void requireRedirectUri(String redirectUri) {
        requirePresent(redirectUri, "redirect_uri");
        if (redirectUri.length() > MAX_REDIRECT_URI_LENGTH) {
            throw new IllegalArgumentException("redirect_uri must be at most 1000 characters");
        }
        URI uri;
        try {
            uri = new URI(redirectUri);
        } catch (URISyntaxException malformed) {
            throw invalidRedirectUri();
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawFragment() != null) {
            throw invalidRedirectUri();
        }
    }

    static void requirePresent(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }

    private static IllegalArgumentException invalidRedirectUri() {
        return new IllegalArgumentException("redirect_uri must be an absolute https URI without a fragment");
    }
}
