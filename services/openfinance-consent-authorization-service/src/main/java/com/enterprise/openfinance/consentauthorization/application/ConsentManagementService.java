package com.enterprise.openfinance.consentauthorization.application;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentEventType;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentManagementUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentEventPort;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@Transactional
public class ConsentManagementService implements ConsentManagementUseCase {

    private final ConsentStore consentStore;
    private final ConsentEventPort consentEventPort;
    private final Clock clock;

    public ConsentManagementService(ConsentStore consentStore, ConsentEventPort consentEventPort, Clock clock) {
        this.consentStore = consentStore;
        this.consentEventPort = consentEventPort;
        this.clock = clock;
    }

    @Override
    public Consent createConsent(CreateConsentCommand command, ConsentRequester requester) {
        Consent consent = Consent.create(command, requester, clock);
        Consent saved = consentStore.save(consent);
        publish(saved, ConsentEventType.CREATED, saved.getCreatedAt());
        return saved;
    }

    /**
     * A pure read: the stored consent is returned unchanged, and callers derive the current status with
     * {@link Consent#statusAt(Instant)}. Persisting EXPIRED is left to commands (authorize, the expiry sweep).
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<Consent> getConsent(String consentId, ConsentRequester requester) {
        return consentStore.findById(consentId)
                .filter(consent -> consent.isVisibleTo(requester));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Consent> listConsentsByCustomer(String customerId, ConsentRequester requester) {
        if (requester == null || !requester.canListConsentsOf(customerId)) {
            throw new ConsentAccessDeniedException();
        }
        return consentStore.findByCustomerId(customerId);
    }

    @Override
    @Transactional(noRollbackFor = IllegalStateException.class)
    public Optional<Consent> authorizeConsent(String consentId, ConsentRequester requester) {
        return consentStore.findByIdForUpdate(consentId)
                .filter(consent -> consent.isVisibleTo(requester))
                .map(consent -> {
                    if (!consent.canBeAuthorizedBy(requester)) {
                        throw new ConsentAccessDeniedException();
                    }
                    ConsentStatus previousStatus = consent.getStatus();
                    try {
                        consent.authorize(Instant.now(clock));
                    } catch (IllegalStateException rejected) {
                        // An attempt past expiry persists the EXPIRED transition and its deterministic fact,
                        // then the rejection is reported (noRollbackFor keeps both).
                        if (previousStatus != consent.getStatus() && consent.getStatus() == ConsentStatus.EXPIRED) {
                            Consent saved = consentStore.save(consent);
                            consentEventPort.publish(ConsentLifecycleEvent.expired(saved));
                        }
                        throw rejected;
                    }
                    Consent saved = consentStore.save(consent);
                    if (previousStatus != saved.getStatus()) {
                        publish(saved, ConsentEventType.AUTHORIZED, saved.getAuthorizedAt());
                    }
                    return saved;
                });
    }

    /**
     * Revokes the consent only; outstanding authorization codes are not touched, because a local transaction does
     * not mutate a second aggregate (DDD principles section 3, rule 7). UAE-C27 asks for codes to be invalidated in
     * the same transaction; the same guarantee comes from {@link #canIssueAuthorizationCode}: every code exchange
     * re-checks the consent under a share lock that conflicts with this command's row lock, so no token is issued
     * for a code once this revocation has committed.
     */
    @Override
    public Optional<Consent> revokeConsent(String consentId, String reason, ConsentRequester requester) {
        return consentStore.findByIdForUpdate(consentId)
                .filter(consent -> consent.canBeRevokedBy(requester))
                .map(consent -> {
                    ConsentStatus previousStatus = consent.getStatus();
                    consent.revoke(reason, Instant.now(clock));
                    Consent saved = consentStore.save(consent);
                    if (previousStatus != saved.getStatus()) {
                        publish(saved, ConsentEventType.REVOKED, saved.getRevokedAt());
                    }
                    return saved;
                });
    }

    /**
     * Joins the caller's transaction and reads the consent under a share lock that lasts until that transaction
     * ends, so a concurrent revoke either commits first and is seen here, or waits until the caller has finished.
     * It never writes: a consent past its expiry is refused without persisting EXPIRED (the expiry sweep does that).
     * <p>
     * {@code MANDATORY}: a caller without a transaction fails fast. With {@code REQUIRED} it would get a transaction
     * of its own that releases the lock on return and reopens the revoke-versus-issue window (UAE-C27).
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean canIssueAuthorizationCode(String consentId, String participantId, Set<String> requiredScopes) {
        if (consentId == null || consentId.isBlank() || participantId == null || participantId.isBlank()) {
            return false;
        }
        return consentStore.findByIdForShare(consentId)
                .map(consent -> consent.permitsAuthorizationCodeFor(participantId, requiredScopes, Instant.now(clock)))
                .orElse(false);
    }

    private void publish(Consent consent, ConsentEventType eventType, Instant occurredAt) {
        consentEventPort.publish(ConsentLifecycleEvent.from(consent, eventType, occurredAt));
    }
}
