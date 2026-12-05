package com.amanahfi.payments.cbdc;

import com.amanahfi.payments.cbdc.domain.CbdcMoneyFormat;
import com.amanahfi.payments.cbdc.domain.CbdcTransfer;
import com.amanahfi.payments.cbdc.domain.CbdcTransferStatus;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;
import com.amanahfi.payments.cbdc.domain.CbdcWalletStatus;
import com.amanahfi.payments.cbdc.domain.InsufficientWalletBalanceException;
import com.amanahfi.payments.cbdc.domain.InvalidCbdcAmountException;
import com.amanahfi.payments.cbdc.domain.TransferNotFoundException;
import com.amanahfi.payments.cbdc.domain.WalletAlreadyExistsException;
import com.amanahfi.payments.cbdc.domain.WalletFrozenException;
import com.amanahfi.payments.cbdc.domain.WalletNotFoundException;
import com.amanahfi.payments.cbdc.infrastructure.config.CbdcMvpConfiguration;
import com.amanahfi.payments.cbdc.infrastructure.web.CbdcMvpController;
import com.amanahfi.payments.cbdc.infrastructure.web.CbdcMvpExceptionHandler;
import com.amanahfi.payments.cbdc.application.CbdcWalletService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigInteger;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {CbdcMvpController.class, CbdcMvpExceptionHandler.class})
@Import(CbdcMvpConfiguration.class)
@Execution(ExecutionMode.SAME_THREAD)
class CbdcWalletDomainAndEdgeTest {

    private static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CbdcWalletService walletService;

    @Test
    void formatsAndParsesMoneyAndValidatesDomainInvariants() {
        assertThat(CbdcMoneyFormat.parseMinorUnits("0.00")).isEqualTo(BigInteger.ZERO);
        assertThat(CbdcMoneyFormat.parsePositiveMinorUnits("150.25")).isEqualTo(BigInteger.valueOf(15025L));
        assertThat(CbdcMoneyFormat.formatMinorUnits(BigInteger.valueOf(85000L))).isEqualTo("850.00");

        assertThatThrownBy(() -> CbdcMoneyFormat.parsePositiveMinorUnits("0.00"))
            .isInstanceOf(InvalidCbdcAmountException.class);
        assertThatThrownBy(() -> CbdcMoneyFormat.parseMinorUnits("-1.00"))
            .isInstanceOf(InvalidCbdcAmountException.class);
        assertThatThrownBy(() -> CbdcMoneyFormat.parseMinorUnits("bad"))
            .isInstanceOf(InvalidCbdcAmountException.class);

        CbdcWallet wallet = CbdcWallet.open("W-1", "u-1", "lfi-demo", "mandate-1", T0);
        assertThat(wallet.getStatus()).isEqualTo(CbdcWalletStatus.ACTIVE);
        assertThat(wallet.drainDomainEvents()).hasSize(1);

        wallet.credit(BigInteger.valueOf(10_000L), T0);
        wallet.debit(BigInteger.valueOf(2_500L), T0);
        assertThat(wallet.getBalanceMinor()).isEqualTo(BigInteger.valueOf(7_500L));

        assertThatThrownBy(() -> wallet.debit(BigInteger.valueOf(9_000L), T0))
            .isInstanceOf(InsufficientWalletBalanceException.class);

        wallet.freeze("AML_ALERT", "mandate-1", T0);
        assertThat(wallet.getStatus()).isEqualTo(CbdcWalletStatus.FROZEN);
        assertThatThrownBy(() -> wallet.debit(BigInteger.TEN, T0))
            .isInstanceOf(WalletFrozenException.class);
        assertThatThrownBy(() -> wallet.credit(BigInteger.TEN, T0))
            .isInstanceOf(WalletFrozenException.class);

        CbdcTransfer tx = new CbdcTransfer(
            "T-1", "T-1", "W-1", "W-2", BigInteger.valueOf(1000L), "AED", CbdcTransferStatus.CONFIRMED, T0
        );
        assertThat(tx.status()).isEqualTo(CbdcTransferStatus.CONFIRMED);
        assertThatThrownBy(() -> new CbdcTransfer(
            "T-2", "T-2", "W-1", "W-1", BigInteger.TEN, "AED", CbdcTransferStatus.CONFIRMED, T0
        )).isInstanceOf(InvalidCbdcAmountException.class);
    }

    @Test
    void mapsErrorStatusCodesAndRejectsUnknownJsonFields() throws Exception {
        when(walletService.getWallet("missing")).thenThrow(new WalletNotFoundException("missing"));
        mockMvc.perform(get("/api/v1/cbdc/digital-dirham/wallet/missing/balance"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("WALLET_NOT_FOUND"));

        when(walletService.getTransferStatus("missing-tx")).thenThrow(new TransferNotFoundException("missing-tx"));
        mockMvc.perform(get("/api/v1/cbdc/digital-dirham/transfer/missing-tx/status"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));

        when(walletService.openWallet(any(), any(), any(), any(), any()))
            .thenThrow(new WalletAlreadyExistsException("duplicate"));
        mockMvc.perform(post("/api/v1/cbdc/digital-dirham/create-wallet")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"walletId\":\"W-1\",\"ownerId\":\"u-1\",\"lfiId\":\"lfi-demo\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("WALLET_CONFLICT"));

        when(walletService.transfer(any(), any(), any(), any(), any(), any()))
            .thenThrow(new InsufficientWalletBalanceException("W-1"));
        mockMvc.perform(post("/api/v1/cbdc/digital-dirham/transfer")
                .header("Idempotency-Key", "T-insuff")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromWalletId\":\"W-1\",\"toWalletId\":\"W-2\",\"amount\":\"5000.00\",\"currency\":\"AED\"}"))
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));

        // Strict DTO rejects unknown fields with 400
        mockMvc.perform(post("/api/v1/cbdc/digital-dirham/create-wallet")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"walletId\":\"W-1\",\"ownerId\":\"u-1\",\"lfiId\":\"lfi-demo\",\"extra\":\"bad\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
}
