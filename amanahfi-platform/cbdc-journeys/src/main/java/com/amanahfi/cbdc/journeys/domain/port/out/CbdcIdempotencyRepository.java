package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcIdempotencyRecord;
import java.util.Optional;

public interface CbdcIdempotencyRepository {
    Optional<CbdcIdempotencyRecord> find(String operation, String idempotencyKey);
    void save(CbdcIdempotencyRecord record);
}
