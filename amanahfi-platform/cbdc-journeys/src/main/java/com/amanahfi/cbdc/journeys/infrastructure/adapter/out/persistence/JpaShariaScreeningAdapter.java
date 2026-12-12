package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaScreening;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcShariaScreeningRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaShariaScreeningAdapter implements CbdcShariaScreeningRepository {

    private final SpringDataCbdcShariaScreeningRepository jpa;

    @PersistenceContext
    private EntityManager entityManager;

    public JpaShariaScreeningAdapter(SpringDataCbdcShariaScreeningRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<CbdcShariaScreening> findByScreeningId(String screeningId) {
        Optional<CbdcShariaScreeningEntity> e = jpa.findById(screeningId);
        if (e.isPresent() && entityManager != null) {
            entityManager.detach(e.get());
        }
        return e.map(CbdcShariaScreeningEntity::toDomain);
    }

    @Override
    public Optional<CbdcShariaScreening> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey) {
        Optional<CbdcShariaScreeningEntity> e = jpa.findBySenderWalletIdAndIdempotencyKey(senderWalletId, idempotencyKey);
        if (e.isPresent() && entityManager != null) {
            entityManager.detach(e.get());
        }
        return e.map(CbdcShariaScreeningEntity::toDomain);
    }

    @Override
    public CbdcShariaScreening save(CbdcShariaScreening screening) {
        return jpa.saveAndFlush(CbdcShariaScreeningEntity.fromDomain(screening)).toDomain();
    }
}
