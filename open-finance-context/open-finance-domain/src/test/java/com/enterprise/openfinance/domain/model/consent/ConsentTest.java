package com.enterprise.openfinance.domain.model.consent;

import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsentTest {

    private ConsentId consentId;
    private CustomerId customerId;
    private ParticipantId participantId;
    private Set<ConsentScope> scopes;
    private ConsentPurpose purpose;

    @BeforeEach
    void setUp() {
        consentId = ConsentId.generate();
        customerId = CustomerId.generate();
        participantId = ParticipantId.of("PARTICIPANT-123");
        scopes = Set.of(ConsentScope.ACCOUNT_INFORMATION, ConsentScope.TRANSACTION_HISTORY);
        purpose = ConsentPurpose.INVESTMENT_SERVICES;
    }

    @Test
    void createConsent_shouldInitializeInPendingStateAndEmitEvent() {
        // Arrange & Act
        LocalDateTime expiryDate = LocalDateTime.now().plusDays(30);
        Consent consent = Consent.create(consentId, customerId, participantId, scopes, purpose, expiryDate);

        // Assert
        assertThat(consent.getId()).isEqualTo(consentId);
        assertThat(consent.getCustomerId()).isEqualTo(customerId);
        assertThat(consent.getParticipantId()).isEqualTo(participantId);
        assertThat(consent.getScopes()).isEqualTo(scopes);
        assertThat(consent.getPurpose()).isEqualTo(purpose);
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.PENDING);
        assertThat(consent.getExpiryDate()).isEqualTo(expiryDate);
        
        var events = consent.getDomainEvents();
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getClass().getSimpleName()).isEqualTo("ConsentCreatedEvent");
    }

    @Test
    void authorizeConsent_shouldChangeStateToAuthorizedAndEmitEvent() {
        // Arrange
        Consent consent = Consent.create(consentId, customerId, participantId, scopes, purpose, LocalDateTime.now().plusDays(30));
        consent.clearDomainEvents(); // Clear initial created event

        // Act
        consent.authorize();

        // Assert
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
        assertThat(consent.getAuthorizedAt()).isNotNull();
        
        var events = consent.getDomainEvents();
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getClass().getSimpleName()).isEqualTo("ConsentAuthorizedEvent");
    }

    @Test
    void authorizeConsent_whenNotPending_shouldThrowException() {
        // Arrange
        Consent consent = Consent.create(consentId, customerId, participantId, scopes, purpose, LocalDateTime.now().plusDays(30));
        consent.authorize(); // Now AUTHORIZED

        // Act & Assert
        assertThatThrownBy(consent::authorize)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot authorize consent that is not pending");
    }

    @Test
    void revokeConsent_shouldChangeStateToRevokedAndEmitEvent() {
        // Arrange
        Consent consent = Consent.create(consentId, customerId, participantId, scopes, purpose, LocalDateTime.now().plusDays(30));
        consent.authorize();
        consent.clearDomainEvents();

        // Act
        consent.revoke("User requested revocation");

        // Assert
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(consent.getRevokedAt()).isNotNull();
        assertThat(consent.getRevocationReason()).isEqualTo("User requested revocation");

        var events = consent.getDomainEvents();
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getClass().getSimpleName()).isEqualTo("ConsentRevokedEvent");
    }

    @Test
    void revokeConsent_withEmptyReason_shouldThrowException() {
        // Arrange
        Consent consent = Consent.create(consentId, customerId, participantId, scopes, purpose, LocalDateTime.now().plusDays(30));

        // Act & Assert
        assertThatThrownBy(() -> consent.revoke(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Revocation reason cannot be null or empty");
    }

    @Test
    void markAsExpired_whenAuthorizedAndExpired_shouldChangeStateToExpired() {
        // Arrange
        Consent consent = Consent.create(consentId, customerId, participantId, scopes, purpose, LocalDateTime.now().minusDays(1));
        consent.authorize();
        consent.clearDomainEvents();

        // Act
        consent.markAsExpired();

        // Assert
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        
        var events = consent.getDomainEvents();
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getClass().getSimpleName()).isEqualTo("ConsentExpiredEvent");
    }

    @Test
    void isExpired_whenExpiryDateInPast_shouldReturnTrue() {
        // Arrange
        Consent consent = Consent.create(consentId, customerId, participantId, scopes, purpose, LocalDateTime.now().minusDays(1));

        // Act
        boolean expired = consent.isExpired();

        // Assert
        assertThat(expired).isTrue();
    }
}
