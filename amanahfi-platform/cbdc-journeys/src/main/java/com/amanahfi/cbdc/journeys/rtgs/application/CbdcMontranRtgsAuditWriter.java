package com.amanahfi.cbdc.journeys.rtgs.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.rtgs.domain.port.out.CbdcMontranRtgsInstructionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Persists CBUAE Montran RTGS audit decisions in an independent {@code REQUIRES_NEW} transaction
 * so fail-closed rejections and saga compensations retain an immutable regulatory audit trail.
 */
@Component
public class CbdcMontranRtgsAuditWriter {

    private final CbdcMontranRtgsInstructionRepository repository;
    private final Clock clock;

    public CbdcMontranRtgsAuditWriter(
            CbdcMontranRtgsInstructionRepository repository,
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
            String instructionOrKeyId,
            String walletId,
            String traceparent
    ) {
        CbdcAuditDecision audit = new CbdcAuditDecision(
                "aud-rtgs-" + UUID.randomUUID(),
                CbdcJourneyCode.MONTRAN_RTGS,
                decision,
                reason,
                actorSubject == null || actorSubject.isBlank() ? "unknown" : actorSubject,
                instructionOrKeyId,
                walletId,
                traceparent,
                Instant.now(clock)
        );
        repository.insertAuditAppendOnly(audit);
        return audit;
    }
}
