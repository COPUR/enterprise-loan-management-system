package com.enterprise.openfinance.consentauthorization.domain.exception;

/**
 * The OAuth 2.0 error codes the embedded authorization-code endpoints report (RFC 6749 sections 4.1.2.1 and 5.2).
 * The HTTP status of each is an adapter concern and is mapped by the web layer.
 */
public enum OAuthError {

    INVALID_REQUEST("invalid_request"),
    UNAUTHORIZED_CLIENT("unauthorized_client"),
    ACCESS_DENIED("access_denied"),
    UNSUPPORTED_RESPONSE_TYPE("unsupported_response_type"),
    INVALID_CLIENT("invalid_client"),
    INVALID_GRANT("invalid_grant"),
    UNSUPPORTED_GRANT_TYPE("unsupported_grant_type");

    private final String code;

    OAuthError(String code) {
        this.code = code;
    }

    /**
     * The registered error code, as written to the {@code error} member of the response.
     */
    public String code() {
        return code;
    }
}
