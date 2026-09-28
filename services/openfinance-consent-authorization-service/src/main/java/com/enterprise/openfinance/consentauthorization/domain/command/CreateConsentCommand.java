package com.enterprise.openfinance.consentauthorization.domain.command;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;

import java.time.Instant;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A consent intent. Identifiers, purpose and scopes are shape-checked and bounded here, within the
 * {@code consents} and {@code consent_scopes} column limits, so no value can reach the database and fail there.
 * Messages never echo the rejected value.
 */
public record CreateConsentCommand(
        String customerId,
        String participantId,
        Set<String> scopes,
        String purpose,
        Instant expiresAt
) {

    /** No supported permission set comes close; a larger set is abuse, not a consent. */
    public static final int MAX_SCOPES = 32;
    /** {@code consent_scopes.scope VARCHAR(80)}. */
    public static final int MAX_SCOPE_LENGTH = 80;

    private static final Pattern IDENTIFIER = Pattern.compile(Consent.IDENTIFIER_REGEX);

    public CreateConsentCommand {
        requireIdentifier(customerId, "customerId");
        requireIdentifier(participantId, "participantId");
        if (scopes == null || scopes.isEmpty()) {
            throw new IllegalArgumentException("at least one scope is required");
        }
        if (scopes.size() > MAX_SCOPES) {
            throw new IllegalArgumentException("at most 32 scopes are allowed");
        }
        for (String scope : scopes) {
            if (isBlank(scope) || scope.trim().length() > MAX_SCOPE_LENGTH) {
                throw new IllegalArgumentException("each scope must be 1-80 characters");
            }
        }
        if (isBlank(purpose)) {
            throw new IllegalArgumentException("purpose is required");
        }
        if (purpose.trim().length() > Consent.MAX_PURPOSE) {
            throw new IllegalArgumentException("purpose must be at most 500 characters");
        }
        if (expiresAt == null) {
            throw new IllegalArgumentException("expiresAt is required");
        }
    }

    private static void requireIdentifier(String value, String name) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(name + " is required");
        }
        if (!IDENTIFIER.matcher(value.trim()).matches()) {
            throw new IllegalArgumentException(name + " must be 1-120 characters from [A-Za-z0-9._:@-]");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
