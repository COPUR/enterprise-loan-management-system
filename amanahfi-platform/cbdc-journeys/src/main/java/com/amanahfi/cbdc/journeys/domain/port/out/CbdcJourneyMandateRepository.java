package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import java.util.Optional;

public interface CbdcJourneyMandateRepository {
    CbdcJourneyMandate save(CbdcJourneyMandate mandate);
    Optional<CbdcJourneyMandate> findByIdForUpdate(String mandateId);
    Optional<CbdcJourneyMandate> findById(String mandateId);
}
