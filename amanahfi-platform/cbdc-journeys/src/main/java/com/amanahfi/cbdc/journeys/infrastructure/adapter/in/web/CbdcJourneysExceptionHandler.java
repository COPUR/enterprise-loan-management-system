package com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.in.web.CbdcJourneysDtos.ProblemDetailsResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.OptimisticLockingFailureException;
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
