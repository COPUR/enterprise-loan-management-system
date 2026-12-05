package com.amanahfi.payments.cbdc.application;

import com.amanahfi.payments.cbdc.domain.CbdcDomainEvent;
import com.amanahfi.payments.cbdc.domain.CbdcMoneyFormat;
import com.amanahfi.payments.cbdc.domain.CbdcTransfer;
import com.amanahfi.payments.cbdc.domain.CbdcTransferStatus;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;
import com.amanahfi.payments.cbdc.domain.InvalidCbdcAmountException;
import com.amanahfi.payments.cbdc.domain.TransferNotFoundException;
import com.amanahfi.payments.cbdc.domain.WalletAlreadyExistsException;
import com.amanahfi.payments.cbdc.domain.WalletNotFoundException;
import com.amanahfi.payments.cbdc.port.out.CbdcCachePort;
import com.amanahfi.payments.cbdc.port.out.CbdcEventOutboxPort;
import com.amanahfi.payments.cbdc.port.out.CbdcTransferStorePort;
import com.amanahfi.payments.cbdc.port.out.CbdcWalletStorePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class CbdcWalletService {

    private final CbdcWalletStorePort walletStore;
    private final CbdcTransferStorePort transferStore;
    private final CbdcCachePort cachePort;
    private final CbdcEventOutboxPort outboxPort;
    private final Clock clock;

    public CbdcWalletService(
        CbdcWalletStorePort walletStore,
        CbdcTransferStorePort transferStore,
        CbdcCachePort cachePort,
        CbdcEventOutboxPort outboxPort,
        Clock clock
    ) {
        this.walletStore = walletStore;
        this.transferStore = transferStore;
        this.cachePort = cachePort;
        this.outboxPort = outboxPort;
        this.clock = clock;
    }

    @Transactional
    public CbdcWallet openWallet(
        String requestedWalletId,
        String ownerId,
        String lfiId,
        String traceparent,
        String mandateId
    ) {
        String walletId = (requestedWalletId == null || requestedWalletId.isBlank())
            ? "W-" + UUID.randomUUID()
            : requestedWalletId.trim();
        if (walletStore.existsById(walletId)) {
            throw new WalletAlreadyExistsException("Wallet already exists: " + walletId);
        }
        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        CbdcWallet wallet = CbdcWallet.open(walletId, ownerId, lfiId, mandateId, clock.instant());
        CbdcWallet saved = walletStore.saveAndFlush(wallet);
        outboxPort.publishAndRecord(saved.drainDomainEvents(), resolvedTrace);
        cachePort.putWallet(saved);
        return saved;
    }

    @Transactional(readOnly = true)
    public CbdcWallet getWallet(String walletId) {
        Optional<CbdcWallet> cached = cachePort.getWallet(walletId);
        if (cached.isPresent()) {
            return cached.get();
        }
        CbdcWallet loaded = walletStore.findById(walletId)
            .orElseThrow(() -> new WalletNotFoundException(walletId));
        cachePort.putWallet(loaded);
        return loaded;
    }

    @Transactional
    public CbdcTransfer transfer(
        String idempotencyKey,
        String fromWalletId,
        String toWalletId,
        String decimalAmount,
        String traceparent,
        String mandateId
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidCbdcAmountException("Idempotency-Key is required for CBDC transfer");
        }
        String normalizedKey = idempotencyKey.trim();
        BigInteger amountMinor = CbdcMoneyFormat.parsePositiveMinorUnits(decimalAmount);

        Optional<CbdcTransfer> cached = cachePort.getTransferByIdempotencyKey(normalizedKey);
        if (cached.isPresent()) {
            return verifyMatchingReplay(cached.get(), fromWalletId, toWalletId, amountMinor);
        }
        Optional<CbdcTransfer> existing = transferStore.findByIdOrIdempotencyKey(normalizedKey);
        if (existing.isPresent()) {
            cachePort.putTransfer(existing.get());
            return verifyMatchingReplay(existing.get(), fromWalletId, toWalletId, amountMinor);
        }

        if (fromWalletId == null || toWalletId == null || fromWalletId.equals(toWalletId)) {
            throw new InvalidCbdcAmountException("fromWalletId and toWalletId must be distinct");
        }

        // Lock wallets in deterministic alphabetical order to prevent database deadlocks
        CbdcWallet fromWallet;
        CbdcWallet toWallet;
        if (fromWalletId.compareTo(toWalletId) <= 0) {
            fromWallet = walletStore.findByIdForUpdate(fromWalletId)
                .orElseThrow(() -> new WalletNotFoundException(fromWalletId));
            toWallet = walletStore.findByIdForUpdate(toWalletId)
                .orElseThrow(() -> new WalletNotFoundException(toWalletId));
        } else {
            toWallet = walletStore.findByIdForUpdate(toWalletId)
                .orElseThrow(() -> new WalletNotFoundException(toWalletId));
            fromWallet = walletStore.findByIdForUpdate(fromWalletId)
                .orElseThrow(() -> new WalletNotFoundException(fromWalletId));
        }

        Instant now = clock.instant();
        fromWallet.debit(amountMinor, now);
        toWallet.credit(amountMinor, now);

        CbdcWallet savedFrom = walletStore.saveAndFlush(fromWallet);
        CbdcWallet savedTo = walletStore.saveAndFlush(toWallet);
        CbdcTransfer confirmed = transferStore.saveAndFlush(new CbdcTransfer(
            normalizedKey,
            normalizedKey,
            savedFrom.getWalletId(),
            savedTo.getWalletId(),
            amountMinor,
            "AED",
            CbdcTransferStatus.CONFIRMED,
            now
        ));

        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        outboxPort.publishAndRecord(
            List.of(new CbdcDomainEvent.DigitalDirhamTransactionConfirmedEvent(
                UUID.randomUUID().toString(),
                confirmed.transferId(),
                confirmed.idempotencyKey(),
                confirmed.fromWalletId(),
                confirmed.toWalletId(),
                confirmed.amountMinor(),
                mandateId,
                now
            )),
            resolvedTrace
        );
        cachePort.putWallet(savedFrom);
        cachePort.putWallet(savedTo);
        cachePort.putTransfer(confirmed);
        return confirmed;
    }

    @Transactional(readOnly = true)
    public CbdcTransfer getTransferStatus(String transferIdOrKey) {
        return transferStore.findByIdOrIdempotencyKey(transferIdOrKey)
            .orElseThrow(() -> new TransferNotFoundException(transferIdOrKey));
    }

    @Transactional
    public CbdcWallet freezeWallet(
        String walletId,
        String reason,
        String traceparent,
        String mandateId
    ) {
        CbdcWallet wallet = walletStore.findByIdForUpdate(walletId)
            .orElseThrow(() -> new WalletNotFoundException(walletId));
        wallet.freeze(reason, mandateId, clock.instant());
        CbdcWallet saved = walletStore.saveAndFlush(wallet);
        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        outboxPort.publishAndRecord(saved.drainDomainEvents(), resolvedTrace);
        cachePort.putWallet(saved);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<CbdcEventOutboxPort.RecordedEvent> listEventsForWallet(String walletId) {
        return outboxPort.findByAggregateId(walletId);
    }

    private static CbdcTransfer verifyMatchingReplay(
        CbdcTransfer existing,
        String fromWalletId,
        String toWalletId,
        BigInteger amountMinor
    ) {
        if (!existing.fromWalletId().equals(fromWalletId)
            || !existing.toWalletId().equals(toWalletId)
            || !existing.amountMinor().equals(amountMinor)) {
            throw new WalletAlreadyExistsException(
                "Idempotency key already used with different transfer parameters: " + existing.idempotencyKey()
            );
        }
        return existing;
    }
}
