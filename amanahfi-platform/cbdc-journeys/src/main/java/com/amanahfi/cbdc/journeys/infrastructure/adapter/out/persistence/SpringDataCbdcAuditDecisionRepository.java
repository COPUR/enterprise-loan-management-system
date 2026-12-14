package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;

public interface SpringDataCbdcAuditDecisionRepository extends JpaRepository<CbdcAuditDecisionEntity, String> {
    List<CbdcAuditDecisionEntity> findAllByOrderByOccurredAtAsc();

    @Query("""
            select sum(case when a.journeyCode = com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode.CB_J4 then 1 else 0 end),
                   sum(case when a.decision in ('FREEZE', 'UNFREEZE') then 1 else 0 end),
                   sum(case when a.decision like 'DENIED%' or a.decision like 'REJECT%' or a.decision like 'FAILED%' then 1 else 0 end)
            from CbdcAuditDecisionEntity a
            """)
    List<Object[]> summarizeDecisions();
}
