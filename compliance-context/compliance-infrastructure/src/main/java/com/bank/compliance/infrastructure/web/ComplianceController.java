package com.bank.compliance.infrastructure.web;

import com.bank.compliance.application.dto.ComplianceScreeningRequest;
import com.bank.compliance.application.dto.ComplianceScreeningResponse;
import com.bank.compliance.domain.port.in.ComplianceScreeningUseCase;
import com.bank.compliance.domain.port.in.TieredComplianceOutcome;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;

@RestController
@RequestMapping("/api/v1/compliance")
public class ComplianceController {
    private final ComplianceScreeningUseCase screeningUseCase;

    public ComplianceController(ComplianceScreeningUseCase screeningUseCase) {
        this.screeningUseCase = Objects.requireNonNull(screeningUseCase, "screeningUseCase is required");
    }

    @PostMapping("/screen")
    public ResponseEntity<ComplianceScreeningResponse> screen(
            @Valid @RequestBody ComplianceScreeningRequest request,
            @RequestHeader(value = "traceparent", required = false) String traceparent
    ) {
        TieredComplianceOutcome outcome = screeningUseCase.screenTiered(request.toCommand(), traceparent);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ComplianceScreeningResponse.from(outcome.result()));
    }

    @GetMapping("/screenings/{transactionId}")
    public ResponseEntity<ComplianceScreeningResponse> find(@PathVariable String transactionId) {
        return screeningUseCase.findByTransactionId(transactionId)
                .map(ComplianceScreeningResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
