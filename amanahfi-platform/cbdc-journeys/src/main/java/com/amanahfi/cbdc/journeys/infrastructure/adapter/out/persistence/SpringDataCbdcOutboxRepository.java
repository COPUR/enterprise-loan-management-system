package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SpringDataCbdcOutboxRepository extends JpaRepository<CbdcOutboxEntity, String> {
    List<CbdcOutboxEntity> findByDeliveryStatusInOrderByCeTimeAsc(Collection<CbdcOutboxEvent.DeliveryStatus> statuses);
    List<CbdcOutboxEntity> findAllByOrderByCeTimeAsc();
    long countByDeliveryStatusIn(Collection<CbdcOutboxEvent.DeliveryStatus> statuses);
}
