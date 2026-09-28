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

    @Override
    public boolean canIssueAuthorizationCode(String consentId, String participantId, Set<String> requiredScopes) {
        if (consentId == null || consentId.isBlank() || participantId == null || participantId.isBlank()) {
            return false;
        }
        Instant now = Instant.now(clock);
        return consentStore.findById(consentId)
                .filter(consent -> consent.isActiveAt(now))
                .filter(consent -> consent.getParticipantId().equals(participantId))
                .map(consent -> consent.coversScopes(requiredScopes))
                .orElse(false);
    }

    private void publish(Consent consent, ConsentEventType eventType, Instant occurredAt) {
        consentEventPort.publish(ConsentLifecycleEvent.from(consent, eventType, occurredAt));
    }
}
