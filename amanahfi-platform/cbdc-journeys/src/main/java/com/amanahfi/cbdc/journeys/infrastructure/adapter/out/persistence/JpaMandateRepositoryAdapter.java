package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyMandate;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcJourneyMandateRepository;
import org.springframework.stereotype.Component;
import java.util.Optional;

@Component
public class JpaMandateRepositoryAdapter implements CbdcJourneyMandateRepository {
    private final SpringDataCbdcJourneyMandateRepository jpa;
    public JpaMandateRepositoryAdapter(SpringDataCbdcJourneyMandateRepository jpa) { this.jpa = jpa; }
    @Override public CbdcJourneyMandate save(CbdcJourneyMandate m) { return jpa.save(CbdcJourneyMandateEntity.fromDomain(m)).toDomain(); }
    @Override public Optional<CbdcJourneyMandate> findByIdForUpdate(String id) { return jpa.findByIdForUpdate(id).map(CbdcJourneyMandateEntity::toDomain); }
    @Override public Optional<CbdcJourneyMandate> findById(String id) { return jpa.findById(id).map(CbdcJourneyMandateEntity::toDomain); }
}
