package com.amanahfi.payments.cbdc.infrastructure.web;

import com.amanahfi.payments.cbdc.application.CbdcTraceparent;
import com.amanahfi.payments.cbdc.application.CbdcWalletService;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.CreateWalletRequest;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.FreezeWalletRequest;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.TransferFundsRequest;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.TransferStatusResponse;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.WalletBalanceResponse;
import com.amanahfi.payments.cbdc.port.out.CbdcEventOutboxPort;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/cbdc/digital-dirham")
public class CbdcMvpController {

    private final CbdcWalletService walletService;

    public CbdcMvpController(CbdcWalletService walletService) {
        this.walletService = walletService;
    }

    @PostMapping("/create-wallet")
    public ResponseEntity<WalletBalanceResponse> createWallet(
        @Valid @RequestBody CreateWalletRequest request,
        @RequestHeader(value = "traceparent", required = false) String traceparent,
        @RequestHeader(value = "X-Mandate-ID", required = false) String mandateId
    ) {
        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        var created = walletService.openWallet(
            request.walletId(),
            request.ownerId(),
            request.lfiId(),
            resolvedTrace,
            mandateId
        );
        return ResponseEntity.status(HttpStatus.CREATED)
            .header("traceparent", resolvedTrace)
            .body(WalletBalanceResponse.fromDomain(created));
    }

    @GetMapping("/wallet/{walletId}/balance")
    public ResponseEntity<WalletBalanceResponse> getWalletBalance(
        @PathVariable("walletId") String walletId,
        @RequestHeader(value = "traceparent", required = false) String traceparent
    ) {
        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        var wallet = walletService.getWallet(walletId);
        return ResponseEntity.ok()
            .header("traceparent", resolvedTrace)
            .body(WalletBalanceResponse.fromDomain(wallet));
    }

    @PostMapping("/transfer")
    public ResponseEntity<TransferStatusResponse> transferFunds(
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "traceparent", required = false) String traceparent,
        @RequestHeader(value = "X-Mandate-ID", required = false) String mandateId,
        @Valid @RequestBody TransferFundsRequest request
    ) {
        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        var transfer = walletService.transfer(
            idempotencyKey,
            request.fromWalletId(),
            request.toWalletId(),
            request.amount(),
            resolvedTrace,
            mandateId
        );
        return ResponseEntity.ok()
            .header("traceparent", resolvedTrace)
            .body(TransferStatusResponse.fromDomain(transfer));
    }

    @GetMapping("/transfer/{transferId}/status")
    public ResponseEntity<TransferStatusResponse> getTransferStatus(
        @PathVariable("transferId") String transferId,
        @RequestHeader(value = "traceparent", required = false) String traceparent
    ) {
        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        var transfer = walletService.getTransferStatus(transferId);
        return ResponseEntity.ok()
            .header("traceparent", resolvedTrace)
            .body(TransferStatusResponse.fromDomain(transfer));
    }

    @PostMapping("/wallet/{walletId}/freeze")
    public ResponseEntity<WalletBalanceResponse> freezeWallet(
        @PathVariable("walletId") String walletId,
        @Valid @RequestBody FreezeWalletRequest request,
        @RequestHeader(value = "traceparent", required = false) String traceparent,
        @RequestHeader(value = "X-Mandate-ID", required = false) String mandateId
    ) {
        String resolvedTrace = CbdcTraceparent.resolveOrGenerate(traceparent);
        var frozen = walletService.freezeWallet(walletId, request.reason(), resolvedTrace, mandateId);
        return ResponseEntity.ok()
            .header("traceparent", resolvedTrace)
            .body(WalletBalanceResponse.fromDomain(frozen));
    }

    @GetMapping("/wallet/{walletId}/events")
    public ResponseEntity<List<CbdcEventOutboxPort.RecordedEvent>> getWalletEvents(
        @PathVariable("walletId") String walletId
    ) {
        return ResponseEntity.ok(walletService.listEventsForWallet(walletId));
    }
}
