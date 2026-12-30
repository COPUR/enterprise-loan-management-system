package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.OutboxAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import java.util.List;

public interface CbdcOutboxRepository {
    CbdcOutboxEvent save(CbdcOutboxEvent event);
    List<CbdcOutboxEvent> findPendingOrFailed();
    List<CbdcOutboxEvent> findAll();
    void markDelivery(String ceId, CbdcOutboxEvent.DeliveryStatus status);
    long countPendingOrFailed();
    OutboxAggregateRow summarizeHealth();
}
