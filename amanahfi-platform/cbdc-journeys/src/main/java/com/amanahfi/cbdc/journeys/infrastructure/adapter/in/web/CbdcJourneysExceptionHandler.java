package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ProblemDetailsResponse;
import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;
import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;
import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;
import com.amanahfi.cbdc.journeys.timeout.domain.exception.CbdcTimeoutSweepBusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class CbdcJourneysExceptionHandler {

    @ExceptionHandler(CbdcJourneyException.class)
    public ResponseEntity<ProblemDetailsResponse> handleDomain(CbdcJourneyException ex, HttpServletRequest request) {
        return ResponseEntity.status(ex.httpStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/" + ex.code(),
                        HttpStatus.valueOf(ex.httpStatus()).getReasonPhrase(),
                        ex.httpStatus(),
                        ex.getMessage(),
                        ex.code(),
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(CbdcJisrKazakhstanBusinessException.class)
    public ResponseEntity<ProblemDetailsResponse> handleJisrKazakhstanBusiness(
            CbdcJisrKazakhstanBusinessException ex,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(ex.httpStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/" + ex.code(),
                        HttpStatus.valueOf(ex.httpStatus()).getReasonPhrase(),
                        ex.httpStatus(),
                        ex.getMessage(),
                        ex.code(),
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(CbdcTimeoutSweepBusinessException.class)
    public ResponseEntity<ProblemDetailsResponse> handleTimeoutSweepBusiness(
            CbdcTimeoutSweepBusinessException ex,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(ex.httpStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/" + ex.code(),
                        HttpStatus.valueOf(ex.httpStatus()).getReasonPhrase(),
                        ex.httpStatus(),
                        ex.getMessage(),
                        ex.code(),
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(CbdcIndiaBridgeBusinessException.class)
    public ResponseEntity<ProblemDetailsResponse> handleIndiaBridgeBusiness(
            CbdcIndiaBridgeBusinessException ex,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(ex.httpStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/" + ex.code(),
                        HttpStatus.valueOf(ex.httpStatus()).getReasonPhrase(),
                        ex.httpStatus(),
                        ex.getMessage(),
                        ex.code(),
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(CbdcRtgsBusinessException.class)
    public ResponseEntity<ProblemDetailsResponse> handleMontranRtgsBusiness(
            CbdcRtgsBusinessException ex,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(ex.httpStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/" + ex.code(),
                        HttpStatus.valueOf(ex.httpStatus()).getReasonPhrase(),
                        ex.httpStatus(),
                        ex.getMessage(),
                        ex.code(),
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetailsResponse> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/forbidden",
                        "Forbidden",
                        403,
                        "Insufficient scope or authority",
                        "forbidden",
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetailsResponse> handleOptimisticLock(OptimisticLockingFailureException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/optimistic_lock_conflict",
                        "Conflict",
                        409,
                        "Concurrent modification conflict on CBDC ledger state",
                        "optimistic_lock_conflict",
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetailsResponse> handlePessimisticLock(PessimisticLockingFailureException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/ledger_lock_conflict",
                        "Conflict",
                        409,
                        "Concurrent lock contention on CBDC ledger state; retry request",
                        "ledger_lock_conflict",
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetailsResponse> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/data_integrity_conflict",
                        "Conflict",
                        409,
                        "Duplicate or conflicting CBDC ledger identifier",
                        "data_integrity_conflict",
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            MissingRequestHeaderException.class,
            HttpMessageNotReadableException.class,
            IllegalArgumentException.class
    })
    public ResponseEntity<ProblemDetailsResponse> handleBadRequest(Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemDetailsResponse(
                        "https://amanahfi.internal/problems/invalid_request",
                        "Bad Request",
                        400,
                        ex.getMessage(),
                        "invalid_request",
                        request.getHeader("X-FAPI-Interaction-ID")
                ));
    }
}
