package com.enterprise.openfinance.consentauthorization.domain.exception;

import java.util.Objects;

/**
 * An authorization or token request the embedded authorization server refuses, with its OAuth error code and a
 * fixed description. Like {@link InvalidAuthorizationGrantException}, it carries no request value, so the
 * description can be returned to the client as {@code error_description}.
 */
public class OAuthGrantException extends RuntimeException {

    private final OAuthError error;

    public OAuthGrantException(OAuthError error, String description) {
        super(description);
        this.error = Objects.requireNonNull(error, "error");
    }

    public OAuthError getError() {
        return error;
    }
}
