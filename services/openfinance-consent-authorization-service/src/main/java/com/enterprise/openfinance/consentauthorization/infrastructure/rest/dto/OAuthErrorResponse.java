package com.enterprise.openfinance.consentauthorization.infrastructure.rest.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * OAuth 2.0 error response body (RFC 6749 section 5.2).
 */
public record OAuthErrorResponse(
        String error,
        @JsonProperty("error_description")
        String errorDescription
) {

    public static OAuthErrorResponse of(String error, String description) {
        return new OAuthErrorResponse(error, description);
    }
}

