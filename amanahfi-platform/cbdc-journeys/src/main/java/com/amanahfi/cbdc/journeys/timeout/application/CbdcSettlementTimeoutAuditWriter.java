package com.amanahfi.cbdc.journeys.timeout.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.timeout.domain.port.out.CbdcEscrowSettlementRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Dedicated REQUIRES_NEW audit writer for CBDC settlement timeout sweep-back and reconciliation
 * so compliance audit records survive rolled-back business rejections (BIAN Rule 5).
 */
@Component
public class CbdcSettlementTimeoutAuditWriter {

    private final CbdcEscrowSettlementRepository repository;
    private final Clock clock;

    public CbdcSettlementTimeoutAuditWriter(CbdcEscrowSettlementRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public CbdcAuditDecision recordIndependentAudit(
            String decision,
            String reason,
            String actorSubject,
            String settlementId,
            String walletId,
            String traceparent
    ) {
        String safeReason = reason == null ? "TIMEOUT_SWEEP_DECISION"
                : (reason.length() > 480 ? reason.substring(0, 480) : reason);
        String safeWallet = (walletId == null || walletId.isBlank()) ? "UNKNOWN" : walletId;
        CbdcAuditDecision audit = new CbdcAuditDecision(
                "aud-timeout-" + UUID.randomUUID(),
                CbdcJourneyCode.TIMEOUT_SWEEP,
                decision,
                safeReason,
                (actorSubject == null || actorSubject.isBlank()) ? "anonymous" : actorSubject,
                settlementId,
                safeWallet,
                traceparent,
                Instant.now(clock)
        );
        repository.insertAuditAppendOnly(audit);
        return audit;
    }
}
