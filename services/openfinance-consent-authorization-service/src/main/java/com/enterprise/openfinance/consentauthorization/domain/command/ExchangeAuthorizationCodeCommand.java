package com.enterprise.openfinance.consentauthorization.domain.command;

import com.enterprise.openfinance.consentauthorization.domain.exception.InvalidAuthorizationGrantException;

import java.util.regex.Pattern;

import static com.enterprise.openfinance.consentauthorization.domain.command.OAuthParameterRules.requireClientId;
import static com.enterprise.openfinance.consentauthorization.domain.command.OAuthParameterRules.requirePresent;
import static com.enterprise.openfinance.consentauthorization.domain.command.OAuthParameterRules.requireRedirectUri;

/**
 * A token request for an authorization code. A missing or malformed request parameter is an
 * {@link IllegalArgumentException} ({@code invalid_request}); a {@code code_verifier} outside the RFC 7636
 * syntax can never match the challenge and is an {@link InvalidAuthorizationGrantException} ({@code invalid_grant},
 * RFC 7636 section 4.6). Both fail before the code is looked up.
 */
public record ExchangeAuthorizationCodeCommand(
        String grantType,
        String code,
        String codeVerifier,
        String clientId,
        String redirectUri
) {

    /** Base64url codes, within {@code authorization_code_grants.code VARCHAR(128)}; issued codes have 43. */
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_-]{43,128}$");
    /** RFC 7636 section 4.1: 43-128 unreserved characters. */
    private static final Pattern CODE_VERIFIER = Pattern.compile("^[A-Za-z0-9\\-._~]{43,128}$");

    public ExchangeAuthorizationCodeCommand {
        requirePresent(grantType, "grant_type");
        requirePresent(code, "code");
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("code is malformed");
        }
        requirePresent(codeVerifier, "code_verifier");
        requireClientId(clientId);
        requireRedirectUri(redirectUri);
        if (!CODE_VERIFIER.matcher(codeVerifier).matches()) {
            throw new InvalidAuthorizationGrantException("code_verifier is invalid");
        }
    }
}
