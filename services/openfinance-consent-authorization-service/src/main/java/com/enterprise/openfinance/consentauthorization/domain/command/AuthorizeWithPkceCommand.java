package com.enterprise.openfinance.consentauthorization.domain.command;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;

import java.util.regex.Pattern;

import static com.enterprise.openfinance.consentauthorization.domain.command.OAuthParameterRules.requireClientId;
import static com.enterprise.openfinance.consentauthorization.domain.command.OAuthParameterRules.requirePresent;
import static com.enterprise.openfinance.consentauthorization.domain.command.OAuthParameterRules.requireRedirectUri;

/**
 * An authorization request. Every value is shape-checked and bounded here, before any lookup or persistence.
 */
public record AuthorizeWithPkceCommand(
        String responseType,
        String clientId,
        String redirectUri,
        String scope,
        String state,
        String consentId,
        String codeChallenge,
        String codeChallengeMethod
) {

    /** {@code authorization_code_grants.scope VARCHAR(1000)}. */
    private static final int MAX_SCOPE_LENGTH = 1000;
    /** RFC 6749 section 3.3 scope-token, at most 80 characters ({@code consent_scopes.scope VARCHAR(80)}). */
    private static final Pattern SCOPE_TOKEN = Pattern.compile("^[\\x21\\x23-\\x5B\\x5D-\\x7E]{1,80}$");
    private static final Pattern SCOPE_DELIMITER = Pattern.compile(" +");
    /** RFC 6749 appendix A.5 state (VSCHAR), bounded to 1024 characters. */
    private static final Pattern STATE = Pattern.compile("^[\\x20-\\x7E]{1,1024}$");
    private static final Pattern CONSENT_ID = Pattern.compile(Consent.CONSENT_ID_REGEX);
    /** RFC 7636 section 4.2: BASE64URL(SHA-256(verifier)) without padding is exactly 43 characters. */
    private static final Pattern S256_CODE_CHALLENGE = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    public AuthorizeWithPkceCommand {
        requirePresent(responseType, "response_type");
        requireClientId(clientId);
        requireRedirectUri(redirectUri);
        requireScope(scope);
        requireState(state);
        requirePresent(consentId, "consent_id");
        if (!CONSENT_ID.matcher(consentId).matches()) {
            throw new IllegalArgumentException("consent_id is malformed");
        }
        requirePresent(codeChallenge, "code_challenge");
        if (!S256_CODE_CHALLENGE.matcher(codeChallenge).matches()) {
            throw new IllegalArgumentException("code_challenge must be 43 base64url characters (S256)");
        }
        requirePresent(codeChallengeMethod, "code_challenge_method");
    }

    private static void requireScope(String scope) {
        requirePresent(scope, "scope");
        if (scope.length() > MAX_SCOPE_LENGTH) {
            throw new IllegalArgumentException("scope must be at most 1000 characters");
        }
        for (String token : SCOPE_DELIMITER.split(scope.strip())) {
            if (!SCOPE_TOKEN.matcher(token).matches()) {
                throw new IllegalArgumentException("scope tokens must be 1-80 RFC 6749 scope characters");
            }
        }
    }

    /**
     * {@code state} is optional; an empty value is treated as absent.
     */
    private static void requireState(String state) {
        if (state != null && !state.isEmpty() && !STATE.matcher(state).matches()) {
            throw new IllegalArgumentException("state must be at most 1024 visible ASCII characters");
        }
    }
}
