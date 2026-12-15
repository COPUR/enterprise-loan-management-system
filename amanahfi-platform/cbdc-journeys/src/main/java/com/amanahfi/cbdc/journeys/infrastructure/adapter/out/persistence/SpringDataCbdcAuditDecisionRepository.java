package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;

public interface SpringDataCbdcAuditDecisionRepository extends JpaRepository<CbdcAuditDecisionEntity, String> {

    interface AuditSummaryProjection {
        Long getPvpSettlementCount();
        Long getFreezeDecisionCount();
        Long getRejectedDecisionCount();
    }

    List<CbdcAuditDecisionEntity> findAllByOrderByOccurredAtAsc();

    @Query("""
            select coalesce(sum(case when a.journeyCode = com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode.CB_J4 and a.decision = 'APPROVED' then 1L else 0L end), 0L) as pvpSettlementCount,
                   coalesce(sum(case when a.decision in ('FREEZE', 'UNFREEZE', 'FROZEN') then 1L else 0L end), 0L) as freezeDecisionCount,
                   coalesce(sum(case when a.journeyCode = com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode.CB_J4_P2P and (a.decision like 'DENIED%' or a.decision like 'REJECT%' or a.decision like 'FAILED%') then 1L else 0L end), 0L) as rejectedDecisionCount
            from CbdcAuditDecisionEntity a
            """)
    AuditSummaryProjection summarizeDecisions();
}
