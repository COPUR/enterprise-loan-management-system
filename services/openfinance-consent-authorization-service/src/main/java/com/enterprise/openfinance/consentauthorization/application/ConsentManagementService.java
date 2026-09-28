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

    @Override
    public Optional<Consent> getConsent(String consentId, ConsentRequester requester) {
        return consentStore.findById(consentId)
                .filter(consent -> consent.isVisibleTo(requester))
                .map(this::refreshExpiryState);
    }

    @Override
    public List<Consent> listConsentsByCustomer(String customerId, ConsentRequester requester) {
        if (requester == null || !requester.canListConsentsOf(customerId)) {
            throw new ConsentAccessDeniedException();
        }
        return consentStore.findByCustomerId(customerId).stream()
                .map(this::refreshExpiryState)
                .toList();
    }

    @Override
    @Transactional(noRollbackFor = IllegalStateException.class)
    public Optional<Consent> authorizeConsent(String consentId, ConsentRequester requester) {
        return consentStore.findById(consentId)
                .filter(consent -> consent.isVisibleTo(requester))
                .map(consent -> {
                    if (!consent.canBeAuthorizedBy(requester)) {
                        throw new ConsentAccessDeniedException();
                    }
                    ConsentStatus previousStatus = consent.getStatus();
                    try {
                        consent.authorize(Instant.now(clock));
                        Consent saved = consentStore.save(consent);
                        if (previousStatus != saved.getStatus()) {
                            publish(saved, ConsentEventType.AUTHORIZED, saved.getAuthorizedAt());
                        }
                        return saved;
                    } catch (RuntimeException exception) {
                        // Persist state transitions (for example AUTHORIZED -> EXPIRED) even when authorization fails.
                        Consent saved = consentStore.save(consent);
                        if (previousStatus != saved.getStatus() && saved.getStatus() == ConsentStatus.EXPIRED) {
                            publish(saved, ConsentEventType.EXPIRED, Instant.now(clock));
                        }
                        throw exception;
                    }
                });
    }

    @Override
    public Optional<Consent> revokeConsent(String consentId, String reason, ConsentRequester requester) {
        return consentStore.findById(consentId)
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
        return consentStore.findById(consentId)
                .map(this::refreshExpiryState)
                .filter(consent -> consent.getStatus() == ConsentStatus.AUTHORIZED)
                .filter(consent -> consent.getParticipantId().equals(participantId))
                .map(consent -> consent.coversScopes(requiredScopes))
                .orElse(false);
    }

    private Consent refreshExpiryState(Consent consent) {
        ConsentStatus previousStatus = consent.getStatus();
        consent.isActive(Instant.now(clock));
        if (previousStatus != consent.getStatus()) {
            Consent saved = consentStore.save(consent);
            publish(saved, ConsentEventType.EXPIRED, Instant.now(clock));
            return saved;
        }
        return consent;
    }

    private void publish(Consent consent, ConsentEventType eventType, Instant occurredAt) {
        consentEventPort.publish(ConsentLifecycleEvent.from(consent, eventType, occurredAt));
    }
}
