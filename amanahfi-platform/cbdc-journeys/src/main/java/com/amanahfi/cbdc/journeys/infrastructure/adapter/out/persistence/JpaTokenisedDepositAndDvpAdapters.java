package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvp;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositTransfer;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTokenisedAssetDvpRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTokenisedDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTokenisedDepositTransferRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaTokenisedDepositAndDvpAdapters {

    @Component
    public static class TokenisedDepositAccountRepo implements CbdcTokenisedDepositAccountRepository {
        private final SpringDataCbdcTokenisedDepositAccountRepository jpa;

        public TokenisedDepositAccountRepo(SpringDataCbdcTokenisedDepositAccountRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcTokenisedDepositAccount save(CbdcTokenisedDepositAccount account) {
            return jpa.saveAndFlush(CbdcTokenisedDepositAccountEntity.fromDomain(account)).toDomain();
        }

        @Override
        public Optional<CbdcTokenisedDepositAccount> findByWalletIssuerCurrencyForUpdate(
                String walletId, String issuerBankCode, String currency) {
            return jpa.findByWalletIssuerCurrencyForUpdate(walletId, issuerBankCode, currency)
                    .map(CbdcTokenisedDepositAccountEntity::toDomain);
        }
    }

    @Component
    public static class TokenisedDepositTransferRepo implements CbdcTokenisedDepositTransferRepository {
        private final SpringDataCbdcTokenisedDepositTransferRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public TokenisedDepositTransferRepo(SpringDataCbdcTokenisedDepositTransferRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcTokenisedDepositTransfer save(CbdcTokenisedDepositTransfer transfer) {
            return jpa.saveAndFlush(CbdcTokenisedDepositTransferEntity.fromDomain(transfer)).toDomain();
        }

        @Override
        public Optional<CbdcTokenisedDepositTransfer> findByWalletIdAndIdempotencyKey(String walletId, String idempotencyKey) {
            Optional<CbdcTokenisedDepositTransferEntity> entity = jpa.findByWalletIdAndIdempotencyKey(walletId, idempotencyKey);
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcTokenisedDepositTransferEntity::toDomain);
        }
    }

    @Component
    public static class TokenisedAssetDvpRepo implements CbdcTokenisedAssetDvpRepository {
        private final SpringDataCbdcTokenisedAssetDvpRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public TokenisedAssetDvpRepo(SpringDataCbdcTokenisedAssetDvpRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcTokenisedAssetDvp save(CbdcTokenisedAssetDvp settlement) {
            return jpa.saveAndFlush(CbdcTokenisedAssetDvpEntity.fromDomain(settlement)).toDomain();
        }

        @Override
        public Optional<CbdcTokenisedAssetDvp> findByDvpOrderId(String dvpOrderId) {
            return detachAndMap(jpa.findById(dvpOrderId));
        }

        @Override
        public Optional<CbdcTokenisedAssetDvp> findByBuyerWalletIdAndIdempotencyKey(String buyerWalletId, String idempotencyKey) {
            return detachAndMap(jpa.findByBuyerWalletIdAndIdempotencyKey(buyerWalletId, idempotencyKey));
        }

        private Optional<CbdcTokenisedAssetDvp> detachAndMap(Optional<CbdcTokenisedAssetDvpEntity> entity) {
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcTokenisedAssetDvpEntity::toDomain);
        }
    }
}
