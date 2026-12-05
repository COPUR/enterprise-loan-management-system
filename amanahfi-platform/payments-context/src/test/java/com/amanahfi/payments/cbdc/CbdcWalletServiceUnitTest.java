package com.amanahfi.payments.cbdc;

import com.amanahfi.payments.cbdc.application.CbdcWalletService;
import com.amanahfi.payments.cbdc.domain.CbdcTransfer;
import com.amanahfi.payments.cbdc.domain.CbdcTransferStatus;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;
import com.amanahfi.payments.cbdc.domain.CbdcWalletStatus;
import com.amanahfi.payments.cbdc.domain.InvalidCbdcAmountException;
import com.amanahfi.payments.cbdc.domain.TransferNotFoundException;
import com.amanahfi.payments.cbdc.domain.WalletAlreadyExistsException;
import com.amanahfi.payments.cbdc.domain.WalletNotFoundException;
import com.amanahfi.payments.cbdc.port.out.CbdcCachePort;
import com.amanahfi.payments.cbdc.port.out.CbdcEventOutboxPort;
import com.amanahfi.payments.cbdc.port.out.CbdcTransferStorePort;
import com.amanahfi.payments.cbdc.port.out.CbdcWalletStorePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CbdcWalletServiceUnitTest {

    private static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");

    private CbdcWalletStorePort walletStore;
    private CbdcTransferStorePort transferStore;
    private CbdcCachePort cachePort;
    private CbdcEventOutboxPort outboxPort;
    private CbdcWalletService service;

    @BeforeEach
    void setUp() {
        walletStore = mock(CbdcWalletStorePort.class);
        transferStore = mock(CbdcTransferStorePort.class);
        cachePort = mock(CbdcCachePort.class);
        outboxPort = mock(CbdcEventOutboxPort.class);
        service = new CbdcWalletService(
            walletStore,
            transferStore,
            cachePort,
            outboxPort,
            Clock.fixed(T0, ZoneOffset.UTC)
        );
    }

    @Test
    void generatesWalletIdRejectsDuplicateAndHandlesCachePaths() {
        when(walletStore.existsById(any())).thenReturn(false);
        when(walletStore.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        CbdcWallet generated = service.openWallet(" ", "u-1", "lfi-demo", null, "mandate-1");
        assertThat(generated.getWalletId()).startsWith("W-");
        verify(cachePort).putWallet(generated);

        when(walletStore.existsById("W-DUP")).thenReturn(true);
        assertThatThrownBy(() -> service.openWallet("W-DUP", "u-1", "lfi-demo", null, "mandate-1"))
            .isInstanceOf(WalletAlreadyExistsException.class);

        when(cachePort.getWallet("W-CACHE")).thenReturn(Optional.of(generated));
        assertThat(service.getWallet("W-CACHE")).isSameAs(generated);
        verify(walletStore, never()).findById("W-CACHE");

        when(cachePort.getWallet("W-MISSING")).thenReturn(Optional.empty());
        when(walletStore.findById("W-MISSING")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getWallet("W-MISSING"))
            .isInstanceOf(WalletNotFoundException.class);
    }

    @Test
    void enforcesTransferValidationIdempotentReplayReverseLockOrderAndAuditLookups() {
        assertThatThrownBy(() -> service.transfer(" ", "W-1", "W-2", "10.00", null, "m"))
            .isInstanceOf(InvalidCbdcAmountException.class);
        assertThatThrownBy(() -> service.transfer("T-self", "W-1", "W-1", "10.00", null, "m"))
            .isInstanceOf(InvalidCbdcAmountException.class);

        CbdcTransfer existing = new CbdcTransfer(
            "T-REPLAY", "T-REPLAY", "W-1", "W-2", BigInteger.valueOf(500L), "AED", CbdcTransferStatus.CONFIRMED, T0
        );
        when(cachePort.getTransferByIdempotencyKey("T-REPLAY")).thenReturn(Optional.of(existing));
        assertThat(service.transfer("T-REPLAY", "W-1", "W-2", "5.00", null, "m")).isSameAs(existing);
        assertThatThrownBy(() -> service.transfer("T-REPLAY", "W-1", "W-2", "6.00", null, "m"))
            .isInstanceOf(WalletAlreadyExistsException.class);

        when(cachePort.getTransferByIdempotencyKey("T-DB")).thenReturn(Optional.empty());
        when(transferStore.findByIdOrIdempotencyKey("T-DB")).thenReturn(Optional.of(existing));
        assertThat(service.transfer("T-DB", "W-1", "W-2", "5.00", null, "m")).isSameAs(existing);
        verify(cachePort).putTransfer(existing);

        // Reverse alphabetical wallet ordering branch (from > to)
        CbdcWallet wB = CbdcWallet.reconstitute(
            "W-B", "u-b", "lfi-demo", "AED", BigInteger.valueOf(10_000L), CbdcWalletStatus.ACTIVE, null, T0, T0, 0L
        );
        CbdcWallet wA = CbdcWallet.reconstitute(
            "W-A", "u-a", "lfi-demo", "AED", BigInteger.ZERO, CbdcWalletStatus.ACTIVE, null, T0, T0, 0L
        );
        when(cachePort.getTransferByIdempotencyKey("T-REV")).thenReturn(Optional.empty());
        when(transferStore.findByIdOrIdempotencyKey("T-REV")).thenReturn(Optional.empty());
        when(walletStore.findByIdForUpdate("W-A")).thenReturn(Optional.of(wA));
        when(walletStore.findByIdForUpdate("W-B")).thenReturn(Optional.of(wB));
        when(walletStore.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(transferStore.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        CbdcTransfer rev = service.transfer("T-REV", "W-B", "W-A", "25.00", null, "mandate-rev");
        assertThat(rev.status()).isEqualTo(CbdcTransferStatus.CONFIRMED);
        assertThat(wB.getBalanceMinor()).isEqualTo(BigInteger.valueOf(7_500L));
        assertThat(wA.getBalanceMinor()).isEqualTo(BigInteger.valueOf(2_500L));

        when(transferStore.findByIdOrIdempotencyKey("T-404")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getTransferStatus("T-404"))
            .isInstanceOf(TransferNotFoundException.class);
        when(transferStore.findByIdOrIdempotencyKey("T-REV")).thenReturn(Optional.of(rev));
        assertThat(service.getTransferStatus("T-REV")).isSameAs(rev);

        when(walletStore.findByIdForUpdate("W-NO")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.freezeWallet("W-NO", "AML", null, "m"))
            .isInstanceOf(WalletNotFoundException.class);

        when(outboxPort.findByAggregateId("W-A")).thenReturn(List.of());
        assertThat(service.listEventsForWallet("W-A")).isEmpty();
    }
}
