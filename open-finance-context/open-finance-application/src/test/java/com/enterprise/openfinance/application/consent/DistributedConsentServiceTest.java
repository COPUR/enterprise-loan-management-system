package com.enterprise.openfinance.application.consent;

import com.enterprise.openfinance.domain.event.EventPriority;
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
import java.util.List;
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

    @Test
    void revokeConsentAsync_shouldPersistAuditAndPublishPriorityEvent() throws Exception {
        Consent consent = activeConsent();
        ConsentRevocationRequest request = ConsentRevocationRequest.builder()
                .consentId(consent.getId())
                .revocationReason("Customer request")
                .interactionId("interaction-revoke-1")
                .revokedBy("customer")
                .ipAddress("10.0.0.8")
                .build();
        when(consentCache.get(consent.getId().getValue())).thenReturn(consent);

        ConsentRevocationResult result = consentService.revokeConsentAsync(request).get();

        assertThat(result.getStatus()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(result.getRevocationReason()).isEqualTo("Customer request");
        assertThat(result.getRevokedAt()).isNotNull();
        verify(consentRepository).save(consent);
        verify(auditTrailService).recordConsentRevocation(
                consent.getId(), "Customer request", "customer", "10.0.0.8");
        verify(metricsCollector).recordConsentRevocation(consent.getParticipantId(), "Customer request");
        verify(eventPublisher, timeout(1_000)).publishAllWithPriority(anyList(), eq(EventPriority.HIGH));
    }

    @Test
    void recordConsentUsageAsync_shouldUseRepositoryFallbackAndPersistUsage() throws Exception {
        Consent consent = activeConsent();
        ConsentUsageRequest request = ConsentUsageRequest.builder()
                .consentId(consent.getId())
                .dataType("transactions")
                .dataSize(4096)
                .build();
        when(consentCache.get(consent.getId().getValue())).thenReturn(null);
        when(consentRepository.findById(consent.getId())).thenReturn(consent);

        ConsentUsageResult result = consentService.recordConsentUsageAsync(request).get();

        assertThat(result.getConsentId()).isEqualTo(consent.getId());
        assertThat(result.getDataType()).isEqualTo("transactions");
        assertThat(result.getRemainingUsageQuota()).isEqualTo(100);
        assertThat(result.getUsageTimestamp()).isNotNull();
        verify(consentRepository).save(consent);
        verify(metricsCollector).recordConsentUsage(consent.getParticipantId(), "transactions", 4096);
        verify(eventStore).saveEvents(eq(consent.getId().getValue()), anyList(), eq(consent.getVersion()));
    }

    @Test
    void getActiveConsentsAsync_shouldMapRepositoryResultsAndTranslateFailures() throws Exception {
        CustomerId customerId = CustomerId.generate();
        Consent consent = activeConsent();
        Optional<ParticipantId> participant = Optional.of(consent.getParticipantId());
        when(consentRepository.findActiveConsentsByCustomer(customerId, participant))
                .thenReturn(List.of(consent));

        List<ConsentSummary> result = consentService.getActiveConsentsAsync(customerId, participant).get();

        assertThat(result).singleElement().satisfies(summary -> {
            assertThat(summary.getConsentId()).isEqualTo(consent.getId());
            assertThat(summary.getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
        });

        CustomerId failedCustomer = CustomerId.generate();
        when(consentRepository.findActiveConsentsByCustomer(failedCustomer, Optional.empty()))
                .thenThrow(new IllegalStateException("database unavailable"));
        assertThatThrownBy(() -> consentService
                .getActiveConsentsAsync(failedCustomer, Optional.empty()).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentQueryException.class)
                .hasRootCauseMessage("database unavailable");
    }

    @Test
    void performConsentCleanupAsync_shouldExpireRowsAndReportIndividualFailures() throws Exception {
        Consent expired = Consent.builder()
                .id(ConsentId.generate())
                .customerId(CustomerId.generate())
                .participantId(ParticipantId.of("TPP-CLEAN-001"))
                .scopes(Set.of(ConsentScope.ACCOUNT_INFORMATION))
                .purpose(ConsentPurpose.ACCOUNT_INFORMATION)
                .createdAt(java.time.LocalDateTime.now().minusDays(40))
                .status(ConsentStatus.AUTHORIZED)
                .expiryDate(java.time.LocalDateTime.now().minusDays(1))
                .build();
        when(consentRepository.findExpiredConsents()).thenReturn(List.of(expired));

        ConsentCleanupResult success = consentService.performConsentCleanupAsync().get();

        assertThat(success.getProcessedCount()).isEqualTo(1);
        assertThat(success.getFailedCount()).isZero();
        assertThat(expired.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        verify(metricsCollector).recordConsentCleanup(1, 1);

        Consent second = activeConsent();
        when(consentRepository.findExpiredConsents()).thenReturn(List.of(second));
        doThrow(new IllegalStateException("write failed"))
                .when(eventStore).saveEvents(eq(second.getId().getValue()), anyList(), anyLong());

        ConsentCleanupResult partial = consentService.performConsentCleanupAsync().get();
        assertThat(partial.getProcessedCount()).isZero();
        assertThat(partial.getFailedCount()).isEqualTo(1);
        verify(metricsCollector).recordConsentCleanup(0, 1);
    }

    @Test
    void performConsentCleanupAsync_shouldHandleEmptyRepository() throws Exception {
        when(consentRepository.findExpiredConsents()).thenReturn(List.of());

        ConsentCleanupResult result = consentService.performConsentCleanupAsync().get();

        assertThat(result.getProcessedCount()).isZero();
        assertThat(result.getFailedCount()).isZero();
        assertThat(result.getCleanupTimestamp()).isNotNull();
        verifyNoInteractions(eventStore);
    }

    @Test
    void createConsentAsync_shouldFailClosedForInvalidOrUnavailableParticipants() {
        ConsentCreationRequest missingCustomer = validCreationRequest().customerId(null).build();
        assertThatThrownBy(() -> consentService.createConsentAsync(missingCustomer).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentCreationException.class);

        ConsentCreationRequest missingParticipant = validCreationRequest().participantId(null).build();
        assertThatThrownBy(() -> consentService.createConsentAsync(missingParticipant).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentCreationException.class);

        ConsentCreationRequest missingScopes = validCreationRequest().scopes(Set.of()).build();
        assertThatThrownBy(() -> consentService.createConsentAsync(missingScopes).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentCreationException.class);

        ConsentCreationRequest missingPurpose = validCreationRequest().purpose(null).build();
        assertThatThrownBy(() -> consentService.createConsentAsync(missingPurpose).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentCreationException.class);

        ConsentCreationRequest rejected = validCreationRequest().build();
        when(cbuaeIntegrationPort.validateParticipant(rejected.getParticipantId())).thenReturn(false);
        assertThatThrownBy(() -> consentService.createConsentAsync(rejected).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentCreationException.class)
                .hasRootCauseMessage("Participant validation failed: Participant not found or inactive in CBUAE directory");

        ConsentCreationRequest unavailable = validCreationRequest()
                .participantId(ParticipantId.of("TPP-UNAVAIL-01"))
                .build();
        when(cbuaeIntegrationPort.validateParticipant(unavailable.getParticipantId()))
                .thenThrow(new IllegalStateException("CBUAE timeout"));
        assertThatThrownBy(() -> consentService.createConsentAsync(unavailable).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentCreationException.class)
                .hasRootCauseMessage("Participant validation failed: CBUAE validation service unavailable");
    }

    @Test
    void createConsentAsync_shouldCapValidityAndTolerateCacheAndPublisherOutages() throws Exception {
        ConsentCreationRequest request = validCreationRequest().validityDays(365).build();
        when(cbuaeIntegrationPort.validateParticipant(request.getParticipantId())).thenReturn(true);
        doThrow(new IllegalStateException("publisher unavailable")).when(eventPublisher).publishAll(anyList());
        doThrow(new IllegalStateException("cache unavailable")).when(consentCache).put(any(Consent.class));

        ConsentCreationResult result = consentService.createConsentAsync(request).get();

        assertThat(result.getExpiresAt()).isBeforeOrEqualTo(java.time.LocalDateTime.now().plusDays(90));
        assertThat(result.getStatus()).isEqualTo(ConsentStatus.PENDING);
        verify(eventPublisher, timeout(1_000)).publishAll(anyList());
        verify(consentCache, timeout(1_000)).put(any(Consent.class));
    }

    @Test
    void mutationFailures_shouldBecomeTypedNoSideEffectResults() {
        ConsentId missingId = ConsentId.generate();
        ConsentAuthorizationRequest authorization = ConsentAuthorizationRequest.builder()
                .consentId(missingId)
                .customerId(CustomerId.generate())
                .authorizationMethod("SCA")
                .build();
        when(consentCache.get(missingId.getValue())).thenReturn(null);
        when(consentRepository.findById(missingId)).thenReturn(null);

        assertThatThrownBy(() -> consentService.authorizeConsentAsync(authorization).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentAuthorizationException.class);
        verify(auditTrailService).recordConsentAuthorizationFailure(
                eq(missingId), eq(authorization.getCustomerId()), contains("Consent not found"));

        Consent inactive = Consent.create(
                ConsentId.generate(), CustomerId.generate(), ParticipantId.of("TPP-INACTIVE-1"),
                Set.of(ConsentScope.ACCOUNT_INFORMATION), ConsentPurpose.ACCOUNT_INFORMATION,
                java.time.LocalDateTime.now().plusDays(10));
        when(consentCache.get(inactive.getId().getValue())).thenReturn(inactive);
        ConsentUsageRequest usage = ConsentUsageRequest.builder()
                .consentId(inactive.getId()).dataType("accounts").dataSize(10).build();

        assertThatThrownBy(() -> consentService.recordConsentUsageAsync(usage).join())
                .hasCauseInstanceOf(DistributedConsentService.ConsentUsageException.class);
        verify(metricsCollector).recordConsentUsageFailure(
                eq(inactive.getId()), eq("accounts"), contains("not active"));
    }

    private Consent activeConsent() {
        Consent consent = Consent.create(
                ConsentId.generate(),
                CustomerId.generate(),
                ParticipantId.of("TPP-ACTIVE-01"),
                Set.of(ConsentScope.ACCOUNT_INFORMATION),
                ConsentPurpose.ACCOUNT_INFORMATION,
                java.time.LocalDateTime.now().plusDays(30));
        consent.authorize();
        consent.clearDomainEvents();
        return consent;
    }

    private ConsentCreationRequest.ConsentCreationRequestBuilder validCreationRequest() {
        return ConsentCreationRequest.builder()
                .customerId(CustomerId.generate())
                .participantId(ParticipantId.of("TPP-CREATE-01"))
                .scopes(Set.of(ConsentScope.ACCOUNT_INFORMATION))
                .purpose(ConsentPurpose.ACCOUNT_INFORMATION)
                .validityDays(30)
                .interactionId("interaction-create");
    }
}
