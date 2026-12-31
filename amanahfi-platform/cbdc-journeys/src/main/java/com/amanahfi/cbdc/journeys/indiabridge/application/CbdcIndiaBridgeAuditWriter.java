package com.amanahfi.cbdc.journeys.indiabridge.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.indiabridge.domain.port.out.CbdcIndiaBridgeSettlementRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Persists UAE-India bilateral CBDC bridge audit records in an independent {@code REQUIRES_NEW} transaction
 * so denied, fail-closed, or rolled-back requests retain an immutable regulatory audit trail.
 */
@Component
public class CbdcIndiaBridgeAuditWriter {

    private final CbdcIndiaBridgeSettlementRepository repository;
    private final Clock clock;

    public CbdcIndiaBridgeAuditWriter(
            CbdcIndiaBridgeSettlementRepository repository,
            Clock clock
    ) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public CbdcAuditDecision recordIndependentAudit(
            String decision,
            String reason,
            String actorSubject,
            String mandateOrSettlementId,
            String walletId,
            String traceparent
    ) {
        CbdcAuditDecision audit = new CbdcAuditDecision(
                "aud-indiabridge-" + UUID.randomUUID(),
                CbdcJourneyCode.INDIA_BRIDGE,
                decision,
                reason,
                actorSubject == null || actorSubject.isBlank() ? "unknown" : actorSubject,
                mandateOrSettlementId,
                walletId,
                traceparent,
                Instant.now(clock)
        );
        repository.insertAuditAppendOnly(audit);
        return audit;
    }
}
