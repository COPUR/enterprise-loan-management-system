package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisoryReportResult;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcInterbankSettlementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcSupervisoryReportRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaInterbankAndSupervisoryAdapters {

    @Component
    public static class InterbankSettlementRepo implements CbdcInterbankSettlementRepository {
        private final SpringDataCbdcInterbankSettlementRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public InterbankSettlementRepo(SpringDataCbdcInterbankSettlementRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public Optional<CbdcInterbankSettlement> findBySettlementId(String settlementId) {
            Optional<CbdcInterbankSettlementEntity> e = jpa.findById(settlementId);
            if (e.isPresent() && entityManager != null) {
                entityManager.detach(e.get());
            }
            return e.map(CbdcInterbankSettlementEntity::toDomain);
        }

        @Override
        public Optional<CbdcInterbankSettlement> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey) {
            Optional<CbdcInterbankSettlementEntity> e = jpa.findBySenderWalletIdAndIdempotencyKey(senderWalletId, idempotencyKey);
            if (e.isPresent() && entityManager != null) {
                entityManager.detach(e.get());
            }
            return e.map(CbdcInterbankSettlementEntity::toDomain);
        }

        @Override
        public long countAll() {
            return jpa.count();
        }

        @Override
        public CbdcInterbankSettlement save(CbdcInterbankSettlement settlement) {
            return jpa.saveAndFlush(CbdcInterbankSettlementEntity.fromDomain(settlement)).toDomain();
        }
    }

    @Component
    public static class SupervisoryReportRepo implements CbdcSupervisoryReportRepository {
        private final SpringDataCbdcSupervisoryReportRepository jpa;
        private final ObjectMapper objectMapper;

        public SupervisoryReportRepo(SpringDataCbdcSupervisoryReportRepository jpa, ObjectMapper objectMapper) {
            this.jpa = jpa;
            this.objectMapper = objectMapper;
        }

        @Override
        public Optional<CbdcSupervisoryReportResult> findByReportId(String reportId) {
            return jpa.findById(reportId).map(e -> e.toDomain(objectMapper));
        }

        @Override
        public CbdcSupervisoryReportResult save(CbdcSupervisoryReportResult report) {
            return jpa.saveAndFlush(CbdcSupervisoryReportEntity.fromDomain(report, objectMapper)).toDomain(objectMapper);
        }
    }
}
