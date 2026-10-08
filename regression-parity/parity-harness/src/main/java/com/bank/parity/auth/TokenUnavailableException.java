package com.bank.parity.auth;

/**
 * No token could be obtained (the token endpoint refused the request or was unreachable). Unlike
 * {@link KeycloakTokenProvider.UnsupportedActorException} this is an environment failure: the step is an ERROR.
 */
public final class TokenUnavailableException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public TokenUnavailableException(String message) {
        super(message);
    }

    public TokenUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
