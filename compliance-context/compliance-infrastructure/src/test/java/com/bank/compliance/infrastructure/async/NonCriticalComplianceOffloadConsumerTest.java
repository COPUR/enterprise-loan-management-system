package com.bank.compliance.infrastructure.async;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NonCriticalComplianceOffloadConsumerTest {

    @Test
    void shouldProcessAllOffloadedCheckIdsAndPreserveNonZeroTraceparent() {
        NonCriticalComplianceOffloadConsumer consumer = new NonCriticalComplianceOffloadConsumer();

        NonCriticalComplianceOffloadEvent event = NonCriticalComplianceOffloadEvent.of(
                "TX-CONSUMER-1",
                "CUST-22",
                ComplianceCheckTier.ELEVATED_SYNCHRONOUS,
                ComplianceDecision.REVIEW,
                List.of("PEP_PERIODIC_ENRICHMENT_AUDIT", "ENHANCED_DUE_DILIGENCE_REPORT"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );

        consumer.consume(event);

        assertThat(consumer.processedCheckCount()).isEqualTo(2);
        assertThat(consumer.processedChecksForTransaction("TX-CONSUMER-1"))
                .containsExactly("PEP_PERIODIC_ENRICHMENT_AUDIT", "ENHANCED_DUE_DILIGENCE_REPORT");
        assertThat(consumer.lastTraceparentForTransaction("TX-CONSUMER-1"))
                .contains("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
    }

    @Test
    void shouldBoundAuditHistoryWhenProcessingHighVolumeOfEvents() {
        NonCriticalComplianceOffloadConsumer consumer = new NonCriticalComplianceOffloadConsumer(3);

        for (int i = 1; i <= 5; i++) {
            consumer.consume(NonCriticalComplianceOffloadEvent.of(
                    "TX-CAP-" + i,
                    "CUST-CAP-" + i,
                    ComplianceCheckTier.ASYNC_OFFLOAD,
                    ComplianceDecision.PASS,
                    List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                    "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
            ));
        }

        assertThat(consumer.processedCheckCount()).isEqualTo(5);
        assertThat(consumer.retainedTransactionCount()).isLessThanOrEqualTo(3);
    }
}
