package com.enterprise.openfinance.consentauthorization.domain.exception;

/**
 * An authorization-code grant input that can never match an issued grant, such as a {@code code_verifier} outside
 * the RFC 7636 section 4.1 syntax. It is a malformed input (an {@link IllegalArgumentException}), but OAuth
 * adapters report it as {@code invalid_grant}, the error RFC 7636 section 4.6 requires for a verifier that does
 * not match the challenge, so a malformed and a wrong verifier look the same to the client.
 * <p>
 * The message never carries the input value.
 */
public class InvalidAuthorizationGrantException extends IllegalArgumentException {

    public InvalidAuthorizationGrantException(String message) {
        super(message);
    }
}
