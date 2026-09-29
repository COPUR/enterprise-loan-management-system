package com.enterprise.openfinance.consentauthorization.domain.model;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class Consent {

    /**
     * Consent ids as {@link #create} generates them: 44 characters, within {@code consents.consent_id VARCHAR(80)}.
     * Adapters use it to reject any other shape before a lookup (TC-SEC-002).
     */
    public static final String CONSENT_ID_REGEX =
            "^CONSENT-[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}$";

    /**
     * Customer and participant identifiers: 1-120 characters ({@code VARCHAR(120)}) from a deliberately narrow,
     * injection-inert set. The documents do not define the format; widen it only against real TPP and customer ids.
     */
    public static final String IDENTIFIER_REGEX = "^[A-Za-z0-9][A-Za-z0-9._:@-]{0,119}$";

    /** {@code consents.purpose VARCHAR(500)}. */
    public static final int MAX_PURPOSE = 500;

    /** {@code consents.revocation_reason VARCHAR(500)}. */
    public static final int MAX_REASON = 500;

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

        // PostgreSQL timestamptz keeps microseconds; truncating here keeps the expiry, and so the deterministic
        // EXPIRED event id derived from it, identical before and after a database round trip.
        return new Consent(
                "CONSENT-" + UUID.randomUUID().toString().toUpperCase(),
                command.customerId().trim(),
                command.participantId().trim(),
                normalizedScopes,
                command.purpose().trim(),
                now,
                command.expiresAt().truncatedTo(ChronoUnit.MICROS));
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

    /**
     * Authorizes a pending consent; idempotent for an authorized one. An attempt past expiry first records the
     * EXPIRED transition (see {@link #expireIfDue(Instant)}) and is then rejected.
     */
    public void authorize(Instant at) {
        if (status == ConsentStatus.REVOKED) {
            throw new IllegalStateException("cannot authorize a revoked consent");
        }
        if (expireIfDue(at) || status == ConsentStatus.EXPIRED) {
            throw new IllegalStateException("cannot authorize an expired consent");
        }
        if (status == ConsentStatus.AUTHORIZED) {
            return;
        }
        status = ConsentStatus.AUTHORIZED;
        authorizedAt = at;
    }

    /**
     * Command: moves a pending or authorized consent whose expiry has passed to EXPIRED.
     *
     * @return {@code true} only when this call made the transition, so the caller records the fact once
     */
    public boolean expireIfDue(Instant now) {
        if ((status == ConsentStatus.PENDING || status == ConsentStatus.AUTHORIZED) && isExpired(now)) {
            status = ConsentStatus.EXPIRED;
            return true;
        }
        return false;
    }

    public void revoke(String reason, Instant at) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("revocation reason is required");
        }
        if (reason.trim().length() > MAX_REASON) {
            throw new IllegalArgumentException("revocation reason must be at most 500 characters");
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

    /**
     * The status as of {@code now}, without changing the aggregate: a pending or authorized consent past its expiry
     * reads as EXPIRED even before the transition is persisted.
     */
    public ConsentStatus statusAt(Instant now) {
        if ((status == ConsentStatus.PENDING || status == ConsentStatus.AUTHORIZED) && isExpired(now)) {
            return ConsentStatus.EXPIRED;
        }
        return status;
    }

    public boolean isActiveAt(Instant now) {
        return statusAt(now) == ConsentStatus.AUTHORIZED;
    }

    /**
     * Whether an authorization code may be issued, or exchanged for a token, for a client of the given participant:
     * the consent is authorized and not past its expiry at {@code now}, is held by that participant and covers the
     * requested scopes.
     */
    public boolean permitsAuthorizationCodeFor(String requestingParticipantId, Set<String> requiredScopes, Instant now) {
        return isActiveAt(now) && participantId.equals(requestingParticipantId) && coversScopes(requiredScopes);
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
