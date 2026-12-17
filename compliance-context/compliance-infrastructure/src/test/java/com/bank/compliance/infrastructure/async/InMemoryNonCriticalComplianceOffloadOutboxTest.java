package com.bank.compliance.infrastructure.async;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryNonCriticalComplianceOffloadOutboxTest {

    @Test
    void shouldRecordQueryLimitAndMarkDispatchedWithBoundedEviction() {
        assertThatThrownBy(() -> new InMemoryNonCriticalComplianceOffloadOutbox(0))
                .isInstanceOf(IllegalArgumentException.class);

        InMemoryNonCriticalComplianceOffloadOutbox outbox = new InMemoryNonCriticalComplianceOffloadOutbox(2);
        NonCriticalComplianceOffloadEvent e1 = event("TX-OB-1");
        NonCriticalComplianceOffloadEvent e2 = event("TX-OB-2");
        NonCriticalComplianceOffloadEvent e3 = event("TX-OB-3");

        outbox.recordPending(e1);
        outbox.recordPending(e2);
        outbox.recordPending(e3);

        assertThat(outbox.findPendingByTransactionId("TX-OB-1")).isEmpty();
        assertThat(outbox.findPendingByTransactionId("TX-OB-2")).contains(e2);
        assertThat(outbox.findPendingByTransactionId("TX-OB-3")).contains(e3);
        assertThat(outbox.findPendingByTransactionId(null)).isEmpty();
        assertThat(outbox.findPending(0)).isEmpty();
        assertThat(outbox.findPending(1)).containsExactly(e2);

        outbox.markDispatched("TX-OB-2");
        outbox.markDispatched(null);
        assertThat(outbox.findPending(10)).containsExactly(e3);
    }

    private static NonCriticalComplianceOffloadEvent event(String txId) {
        return NonCriticalComplianceOffloadEvent.of(
                txId,
                "CUST-OB",
                ComplianceCheckTier.ASYNC_OFFLOAD,
                ComplianceDecision.PASS,
                java.util.List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );
    }
}
