package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgeFxQuote;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgePvpSettlement;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMbridgeFxQuoteRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMbridgePvpSettlementRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaMbridgeAdapters {

    @Component
    public static class MbridgeFxQuoteRepo implements CbdcMbridgeFxQuoteRepository {
        private final SpringDataCbdcMbridgeFxQuoteRepository jpa;

        public MbridgeFxQuoteRepo(SpringDataCbdcMbridgeFxQuoteRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcMbridgeFxQuote save(CbdcMbridgeFxQuote quote) {
            return jpa.saveAndFlush(CbdcMbridgeFxQuoteEntity.fromDomain(quote)).toDomain();
        }

        @Override
        public Optional<CbdcMbridgeFxQuote> findById(String quoteId) {
            return jpa.findById(quoteId).map(CbdcMbridgeFxQuoteEntity::toDomain);
        }

        @Override
        public Optional<CbdcMbridgeFxQuote> findByIdForUpdate(String quoteId) {
            return jpa.findByQuoteIdForUpdate(quoteId).map(CbdcMbridgeFxQuoteEntity::toDomain);
        }
    }

    @Component
    public static class MbridgePvpSettlementRepo implements CbdcMbridgePvpSettlementRepository {
        private final SpringDataCbdcMbridgePvpSettlementRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public MbridgePvpSettlementRepo(SpringDataCbdcMbridgePvpSettlementRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcMbridgePvpSettlement save(CbdcMbridgePvpSettlement settlement) {
            return jpa.saveAndFlush(CbdcMbridgePvpSettlementEntity.fromDomain(settlement)).toDomain();
        }

        @Override
        public Optional<CbdcMbridgePvpSettlement> findByQuoteId(String quoteId) {
            return detachAndMap(jpa.findByQuoteId(quoteId));
        }

        @Override
        public Optional<CbdcMbridgePvpSettlement> findBySourceWalletIdAndIdempotencyKey(String sourceWalletId, String idempotencyKey) {
            return detachAndMap(jpa.findBySourceWalletIdAndIdempotencyKey(sourceWalletId, idempotencyKey));
        }

        private Optional<CbdcMbridgePvpSettlement> detachAndMap(Optional<CbdcMbridgePvpSettlementEntity> entity) {
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcMbridgePvpSettlementEntity::toDomain);
        }
    }
}
