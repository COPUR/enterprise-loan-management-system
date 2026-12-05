package com.amanahfi.payments.cbdc.infrastructure.persistence;

import com.amanahfi.payments.cbdc.domain.CbdcDomainEvent;
import com.amanahfi.payments.cbdc.domain.CbdcTransfer;
import com.amanahfi.payments.cbdc.domain.CbdcTransferStatus;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;
import com.amanahfi.payments.cbdc.domain.CbdcWalletStatus;
import com.amanahfi.payments.cbdc.domain.WalletAlreadyExistsException;
import com.amanahfi.payments.cbdc.port.out.CbdcTransferStorePort;
import com.amanahfi.payments.cbdc.port.out.CbdcWalletStorePort;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

@Repository
public class CbdcMvpPersistenceAdapter implements CbdcWalletStorePort, CbdcTransferStorePort {

    private final CbdcMvpWalletJpaRepository walletRepository;
    private final CbdcMvpTransferJpaRepository transferRepository;

    public CbdcMvpPersistenceAdapter(
        CbdcMvpWalletJpaRepository walletRepository,
        CbdcMvpTransferJpaRepository transferRepository
    ) {
        this.walletRepository = walletRepository;
        this.transferRepository = transferRepository;
    }

    @Override
    public CbdcWallet saveAndFlush(CbdcWallet wallet) {
        List<CbdcDomainEvent> pendingEvents = wallet.drainDomainEvents();
        CbdcMvpWalletJpaEntity entity = new CbdcMvpWalletJpaEntity(
            wallet.getWalletId(),
            wallet.getOwnerId(),
            wallet.getLfiId(),
            wallet.getCurrency(),
            wallet.getBalanceMinor().longValueExact(),
            wallet.getStatus().name(),
            wallet.getFreezeReason(),
            wallet.getVersion(),
            wallet.getCreatedAt(),
            wallet.getUpdatedAt()
        );
        try {
            CbdcMvpWalletJpaEntity saved = walletRepository.saveAndFlush(entity);
            CbdcWallet reconstituted = toDomain(saved);
            reconstituted.reattachEvents(pendingEvents);
            return reconstituted;
        } catch (OptimisticLockingFailureException ex) {
            throw new WalletAlreadyExistsException("Concurrent wallet modification for " + wallet.getWalletId());
        }
    }

    @Override
    public Optional<CbdcWallet> findById(String walletId) {
        return walletRepository.findById(walletId).map(CbdcMvpPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<CbdcWallet> findByIdForUpdate(String walletId) {
        return walletRepository.findByIdForUpdate(walletId).map(CbdcMvpPersistenceAdapter::toDomain);
    }

    @Override
    public boolean existsById(String walletId) {
        return walletRepository.existsById(walletId);
    }

    @Override
    public CbdcTransfer saveAndFlush(CbdcTransfer transfer) {
        CbdcMvpTransferJpaEntity saved = transferRepository.saveAndFlush(new CbdcMvpTransferJpaEntity(
            transfer.transferId(),
            transfer.idempotencyKey(),
            transfer.fromWalletId(),
            transfer.toWalletId(),
            transfer.amountMinor().longValueExact(),
            transfer.currency(),
            transfer.status().name(),
            transfer.createdAt()
        ));
        return toTransferDomain(saved);
    }

    @Override
    public Optional<CbdcTransfer> findByIdOrIdempotencyKey(String identifier) {
        return transferRepository.findByIdOrIdempotencyKey(identifier).map(CbdcMvpPersistenceAdapter::toTransferDomain);
    }

    private static CbdcWallet toDomain(CbdcMvpWalletJpaEntity entity) {
        return CbdcWallet.reconstitute(
            entity.getWalletId(),
            entity.getOwnerId(),
            entity.getLfiId(),
            entity.getCurrency(),
            BigInteger.valueOf(entity.getBalanceMinor()),
            CbdcWalletStatus.valueOf(entity.getStatus()),
            entity.getFreezeReason(),
            entity.getCreatedAt(),
            entity.getUpdatedAt(),
            entity.getVersion()
        );
    }

    private static CbdcTransfer toTransferDomain(CbdcMvpTransferJpaEntity entity) {
        return new CbdcTransfer(
            entity.getTransferId(),
            entity.getIdempotencyKey(),
            entity.getFromWalletId(),
            entity.getToWalletId(),
            BigInteger.valueOf(entity.getAmountMinor()),
            entity.getCurrency(),
            CbdcTransferStatus.valueOf(entity.getStatus()),
            entity.getCreatedAt()
        );
    }
}
