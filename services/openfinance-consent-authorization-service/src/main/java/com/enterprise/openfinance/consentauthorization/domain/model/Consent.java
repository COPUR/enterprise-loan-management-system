package com.enterprise.openfinance.consentauthorization.domain.model;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class Consent {

    private static final Pattern SCOPE_SEPARATOR_PATTERN = Pattern.compile("[^A-Z0-9]");

    private static final Set<String> SUPPORTED_SCOPES = Set.of(
            "READACCOUNTS",
            "READBALANCES",
            "READTRANSACTIONS",
            "READBENEFICIARIES",
            "READDIRECTDEBITS",
            "READSTANDINGORDERS",
            "READPARTIES",
            "READSCHEDULEDPAYMENTS",
            "INITIATEPAYMENTS",
            "INITIATEBULKPAYMENTS",
            "INITIATEVRP",
            "READPOLICIES",
            "READPRODUCTS",
            "READATMS"
    );

    private final String consentId;
    private final String customerId;
    private final String participantId;
    private final Set<String> scopes;
    private final String purpose;
    private final Instant createdAt;
    private final Instant expiresAt;
    private ConsentStatus status;
    private Instant authorizedAt;
    private Instant revokedAt;
    private String revocationReason;

    private Consent(
            String consentId,
            String customerId,
            String participantId,
            Set<String> scopes,
            String purpose,
            Instant createdAt,
            Instant expiresAt) {
        this.consentId = consentId;
        this.customerId = customerId;
        this.participantId = participantId;
        this.scopes = Set.copyOf(scopes);
        this.purpose = purpose;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.status = ConsentStatus.PENDING;
    }

    /**
     * Creates a consent intent on behalf of the requesting participant. A client can only create consents for
     * its own participant id; the check runs before any validation or state change.
     */
    public static Consent create(CreateConsentCommand command, ConsentRequester requester, Clock clock) {
        if (requester == null || !requester.isParticipant(command.participantId().trim())) {
            throw new ConsentAccessDeniedException();
        }
        return create(command, clock);
    }

    private static Consent create(CreateConsentCommand command, Clock clock) {
        Instant now = Instant.now(clock);
        if (!command.expiresAt().isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be in the future");
        }

        Set<String> normalizedScopes = new LinkedHashSet<>();
        for (String scope : command.scopes()) {
            String normalizedScope = normalizeScope(scope);
            if (!SUPPORTED_SCOPES.contains(normalizedScope)) {
                throw new IllegalArgumentException("invalid scope: " + scope);
            }
            normalizedScopes.add(normalizedScope);
        }

        return new Consent(
                "CONSENT-" + UUID.randomUUID().toString().toUpperCase(),
                command.customerId().trim(),
                command.participantId().trim(),
                normalizedScopes,
                command.purpose().trim(),
                now,
                command.expiresAt());
    }

    public static Consent restore(
            String consentId,
            String customerId,
            String participantId,
            Set<String> scopes,
            String purpose,
            Instant createdAt,
            Instant expiresAt,
            ConsentStatus status,
            Instant authorizedAt,
            Instant revokedAt,
            String revocationReason) {
        if (consentId == null || consentId.isBlank()) {
            throw new IllegalArgumentException("consentId is required");
        }
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        Consent consent = new Consent(
                consentId.trim(),
                customerId.trim(),
                participantId.trim(),
                scopes,
                purpose.trim(),
                createdAt,
                expiresAt);
        consent.status = status;
        consent.authorizedAt = authorizedAt;
        consent.revokedAt = revokedAt;
        consent.revocationReason = revocationReason;
        return consent;
    }

    /**
     * A consent is visible to the participant that holds it and, through a first-party channel, to the PSU who
     * gave it. Anyone else must not learn that it exists.
     */
    public boolean isVisibleTo(ConsentRequester requester) {
        return requester != null
                && (requester.isParticipant(participantId)
                || (requester.firstPartyChannel() && requester.isCustomer(customerId)));
    }

    /**
     * Only the PSU who gave the consent can authorize it, in the bank's first-party channel and with strong
     * customer authentication; never the TPP that requested it.
     */
    public boolean canBeAuthorizedBy(ConsentRequester requester) {
        return requester != null
                && requester.firstPartyChannel()
                && requester.strongCustomerAuthentication()
                && requester.isCustomer(customerId);
    }

    /**
     * The holding participant or the PSU (first-party channel) can revoke at any time.
     */
    public boolean canBeRevokedBy(ConsentRequester requester) {
        return isVisibleTo(requester);
    }

    public void authorize(Instant at) {
        if (status == ConsentStatus.REVOKED) {
            throw new IllegalStateException("cannot authorize a revoked consent");
        }
        if (isExpired(at)) {
            status = ConsentStatus.EXPIRED;
            throw new IllegalStateException("cannot authorize an expired consent");
        }
        if (status == ConsentStatus.AUTHORIZED) {
            return;
        }
        status = ConsentStatus.AUTHORIZED;
        authorizedAt = at;
    }

    public void revoke(String reason, Instant at) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("revocation reason is required");
        }
        if (status == ConsentStatus.REVOKED) {
            return;
        }
        status = ConsentStatus.REVOKED;
        revokedAt = at;
        revocationReason = reason.trim();
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isActive(Instant now) {
        if (status != ConsentStatus.REVOKED && isExpired(now)) {
            status = ConsentStatus.EXPIRED;
        }
        if (status != ConsentStatus.AUTHORIZED) {
            return false;
        }
        return true;
    }

    public boolean coversScopes(Set<String> requiredScopes) {
        if (requiredScopes == null || requiredScopes.isEmpty()) {
            return true;
        }

        Set<String> normalizedRequired = new LinkedHashSet<>();
        for (String scope : requiredScopes) {
            normalizedRequired.add(normalizeScope(scope));
        }
        return scopes.containsAll(normalizedRequired);
    }

    private static String normalizeScope(String scope) {
        if (scope == null || scope.isBlank()) {
            throw new IllegalArgumentException("scope cannot be blank");
        }
        String upper = scope.trim().toUpperCase(Locale.ROOT);
        String canonical = SCOPE_SEPARATOR_PATTERN.matcher(upper).replaceAll("");
        if (canonical.isBlank()) {
            throw new IllegalArgumentException("scope cannot be blank");
        }
        return canonical;
    }

    public String getConsentId() {
        return consentId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getParticipantId() {
        return participantId;
    }

    public Set<String> getScopes() {
        return scopes;
    }

    public String getPurpose() {
        return purpose;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public ConsentStatus getStatus() {
        return status;
    }

    public Instant getAuthorizedAt() {
        return authorizedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevocationReason() {
        return revocationReason;
    }
}
