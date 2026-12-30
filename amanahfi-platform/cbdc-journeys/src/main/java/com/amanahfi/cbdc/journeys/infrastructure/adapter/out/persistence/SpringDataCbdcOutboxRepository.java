package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SpringDataCbdcOutboxRepository extends JpaRepository<CbdcOutboxEntity, String> {

    interface OutboxHealthProjection {
        Long getPendingOrFailedCount();
        Long getPublishedCount();
    }

    List<CbdcOutboxEntity> findByDeliveryStatusInOrderByCeTimeAsc(Collection<CbdcOutboxEvent.DeliveryStatus> statuses);
    List<CbdcOutboxEntity> findAllByOrderByCeTimeAsc();
    long countByDeliveryStatusIn(Collection<CbdcOutboxEvent.DeliveryStatus> statuses);

    @Query("""
            select coalesce(sum(case when o.deliveryStatus in :pendingStatuses then 1L else 0L end), 0L) as pendingOrFailedCount,
                   coalesce(sum(case when o.deliveryStatus = :publishedStatus then 1L else 0L end), 0L) as publishedCount
            from CbdcOutboxEntity o
            """)
    OutboxHealthProjection summarizeHealth(
            @Param("pendingStatuses") Collection<CbdcOutboxEvent.DeliveryStatus> pendingStatuses,
            @Param("publishedStatus") CbdcOutboxEvent.DeliveryStatus publishedStatus
    );
}
