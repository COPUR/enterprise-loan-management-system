package com.amanahfi.cbdc.journeys.jisrkz.application;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.jisrkz.domain.port.out.CbdcJisrKazakhstanSettlementRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Dedicated REQUIRES_NEW audit writer for Jisr Kazakhstan (NBK lead participant) settlements so
 * audit decisions survive rolled-back business transactions (BIAN Rule 5: Audit REQUIRES_NEW).
 */
@Component
public class CbdcJisrKazakhstanAuditWriter {

    private final CbdcJisrKazakhstanSettlementRepository settlementRepository;
    private final Clock clock;

    public CbdcJisrKazakhstanAuditWriter(
            CbdcJisrKazakhstanSettlementRepository settlementRepository,
            Clock clock
    ) {
        this.settlementRepository = settlementRepository;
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
        String safeReason = reason == null ? "JISR_KZ_DECISION" : (reason.length() > 480 ? reason.substring(0, 480) : reason);
        String safeWallet = (walletId == null || walletId.isBlank()) ? "UNKNOWN" : walletId;
        CbdcAuditDecision audit = new CbdcAuditDecision(
                "aud-jisrkz-" + UUID.randomUUID(),
                CbdcJourneyCode.JISR_KZ,
                decision,
                safeReason,
                actorSubject == null || actorSubject.isBlank() ? "anonymous" : actorSubject,
                settlementId,
                safeWallet,
                traceparent,
                Instant.now(clock)
        );
        settlementRepository.insertAuditAppendOnly(audit);
        return audit;
    }
}
