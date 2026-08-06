package com.enterprise.openfinance.domain.service;

import com.enterprise.openfinance.domain.model.consent.*;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import com.enterprise.openfinance.domain.port.output.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DistributedConsentServiceTest {

    @Mock private EventStore eventStore;
    @Mock private ConsentRepository consentRepository;
    @Mock private ParticipantRepository participantRepository;
    @Mock private CBUAEIntegrationPort cbuaeIntegrationPort;
    @Mock private DomainEventPublisher eventPublisher;
    @Mock private ConsentCache consentCache;
    @Mock private ConsentMetricsCollector metricsCollector;
    @Mock private AuditTrailService auditTrailService;
    @Mock private SecurityComplianceService securityComplianceService;

    private DistributedConsentService consentService;

    @BeforeEach
    void setUp() {
        consentService = new DistributedConsentService(
                eventStore,
                consentRepository,
                participantRepository,
                cbuaeIntegrationPort,
                eventPublisher,
                consentCache,
                metricsCollector,
                auditTrailService,
                securityComplianceService
        );
    }

    /**
     * Use Case: BIAN / Berlin Group - Account Information Service (AIS) for Loan Details.
     * A Third-Party Provider (TPP) requests access to a customer's loan details.
     */
    @Test
    void createConsentAsync_AISForLoanDetails_shouldCreateConsentAndSave() throws Exception {
        // Arrange
        ConsentCreationRequest request = ConsentCreationRequest.builder()
                .customerId(CustomerId.generate())
                .participantId(ParticipantId.of("TPP-LOAN-1"))
                .scopes(Set.of(ConsentScope.LOAN_DETAILS, ConsentScope.ACCOUNT_INFORMATION))
                .purpose(ConsentPurpose.LOAN_APPLICATION)
                .validityDays(90)
                .interactionId("interaction-loan-ais-123")
                .build();

        // Let security check pass
        when(cbuaeIntegrationPort.validateParticipant(request.getParticipantId())).thenReturn(true);

        // Act
        CompletableFuture<ConsentCreationResult> futureResult = consentService.createConsentAsync(request);
        ConsentCreationResult result = futureResult.get(); // Wait for completion

        // Assert
        assertThat(result.getConsentId()).isNotNull();

        // Verify repository save
        ArgumentCaptor<Consent> consentCaptor = ArgumentCaptor.forClass(Consent.class);
        verify(consentRepository).save(consentCaptor.capture());
        Consent savedConsent = consentCaptor.getValue();
        assertThat(savedConsent.getCustomerId()).isEqualTo(request.getCustomerId());
        assertThat(savedConsent.getScopes()).contains(ConsentScope.LOAN_DETAILS);
        
        // Verify event sourcing
        verify(eventStore).saveEvents(eq(savedConsent.getId().getValue()), anyList(), eq(0L));
    }

    /**
     * Use Case: BIAN / Berlin Group - Payment Initiation Service (PIS).
     * A Third-Party Provider (TPP) initiates a payment on behalf of the customer.
     */
    @Test
    void authorizeConsentAsync_PIS_shouldAuthorizeConsentAndEmitEvents() throws Exception {
        // Arrange
        ConsentAuthorizationRequest request = ConsentAuthorizationRequest.builder()
                .consentId(ConsentId.generate())
                .customerId(CustomerId.generate())
                .authorizationMethod("SCA-REDIRECT")
                .interactionId("interaction-pis-456")
                .userAgent("Mobile-App/1.0")
                .ipAddress("10.0.0.5")
                .build();

        Consent mockConsent = mock(Consent.class);
        when(mockConsent.getId()).thenReturn(request.getConsentId());
        when(mockConsent.getParticipantId()).thenReturn(ParticipantId.of("TPP-PAY-1"));
        
        when(consentCache.get(request.getConsentId().getValue())).thenReturn(mockConsent);

        // Act
        CompletableFuture<ConsentAuthorizationResult> futureResult = consentService.authorizeConsentAsync(request);
        ConsentAuthorizationResult result = futureResult.get();

        // Assert
        assertThat(result.isAuthorized()).isTrue();
        
        verify(mockConsent).authorize();
        verify(consentRepository).save(mockConsent);
        
        // Verify audit trail for PCI-DSS/Berlin Group compliance
        verify(auditTrailService).recordConsentAuthorization(
                eq(request.getConsentId()),
                eq(request.getCustomerId()),
                eq("SCA-REDIRECT"),
                eq("10.0.0.5"),
                eq("Mobile-App/1.0")
        );
    }
}
