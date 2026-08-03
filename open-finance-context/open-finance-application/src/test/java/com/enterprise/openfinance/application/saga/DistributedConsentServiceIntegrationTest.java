package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.*;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import com.enterprise.openfinance.domain.port.output.*;
import com.enterprise.openfinance.application.consent.DistributedConsentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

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

    @MockBean
    private EventStore eventStore;

    @MockBean
    private ConsentRepository consentRepository;

    @MockBean
    private ParticipantRepository participantRepository;

    @MockBean
    private CBUAEIntegrationPort cbuaeIntegrationPort;

    @MockBean
    private DomainEventPublisher eventPublisher;

    @MockBean
    private ConsentCache consentCache;

    @MockBean
    private ConsentMetricsCollector metricsCollector;

    @MockBean
    private AuditTrailService auditTrailService;

    @MockBean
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
