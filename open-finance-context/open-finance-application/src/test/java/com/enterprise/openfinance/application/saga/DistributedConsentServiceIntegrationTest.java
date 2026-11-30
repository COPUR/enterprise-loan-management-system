package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.*;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import com.enterprise.openfinance.domain.port.output.*;
import com.enterprise.openfinance.application.consent.DistributedConsentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(classes = { DistributedConsentService.class })
@ActiveProfiles("test")
public class DistributedConsentServiceIntegrationTest {

    @Autowired
    private DistributedConsentService distributedConsentService;

    @MockitoBean
    private EventStore eventStore;

    @MockitoBean
    private ConsentRepository consentRepository;

    @MockitoBean
    private ParticipantRepository participantRepository;

    @MockitoBean
    private CBUAEIntegrationPort cbuaeIntegrationPort;

    @MockitoBean
    private DomainEventPublisher eventPublisher;

    @MockitoBean
    private ConsentCache consentCache;

    @MockitoBean
    private ConsentMetricsCollector metricsCollector;

    @MockitoBean
    private AuditTrailService auditTrailService;

    @MockitoBean
    private SecurityComplianceService securityComplianceService;

    @Test
    void contextLoads_and_canCreateConsent() throws Exception {
        // Arrange
        ConsentCreationRequest request = ConsentCreationRequest.builder()
                .customerId(CustomerId.generate())
                .participantId(ParticipantId.of("TPP-INTEGRATION-1"))
                .scopes(Set.of(ConsentScope.ACCOUNT_INFORMATION))
                .purpose(ConsentPurpose.ACCOUNT_INFORMATION)
                .validityDays(30)
                .interactionId("test-interaction")
                .build();

        // Let security checks pass
        when(cbuaeIntegrationPort.validateParticipant(request.getParticipantId())).thenReturn(true);

        // Act
        CompletableFuture<ConsentCreationResult> futureResult = distributedConsentService.createConsentAsync(request);
        ConsentCreationResult result = futureResult.get(5, TimeUnit.SECONDS);

        // Assert
        assertThat(result.getConsentId()).isNotNull();
        assertThat(result.getStatus()).isEqualTo(ConsentStatus.PENDING);

        // Verify that the mocked external ports were interacted with successfully
        verify(cbuaeIntegrationPort).validateParticipant(request.getParticipantId());
        verify(consentRepository).save(any(Consent.class));
        verify(eventStore).saveEvents(eq(result.getConsentId().getValue()), anyList(), eq(0L));
    }
}
