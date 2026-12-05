package com.amanahfi.payments.cbdc.infrastructure.web;

import com.amanahfi.payments.cbdc.domain.CbdcMvpException;
import com.amanahfi.payments.cbdc.domain.InsufficientWalletBalanceException;
import com.amanahfi.payments.cbdc.domain.InvalidCbdcAmountException;
import com.amanahfi.payments.cbdc.domain.TransferNotFoundException;
import com.amanahfi.payments.cbdc.domain.WalletAlreadyExistsException;
import com.amanahfi.payments.cbdc.domain.WalletFrozenException;
import com.amanahfi.payments.cbdc.domain.WalletNotFoundException;
import com.amanahfi.payments.cbdc.infrastructure.web.dto.CbdcProblemResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = CbdcMvpController.class)
public class CbdcMvpExceptionHandler {

    @ExceptionHandler({WalletFrozenException.class, WalletAlreadyExistsException.class})
    public ResponseEntity<CbdcProblemResponse> handleConflict(CbdcMvpException ex, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, ex.getCode(), ex.getMessage(), request);
    }

    @ExceptionHandler({WalletNotFoundException.class, TransferNotFoundException.class})
    public ResponseEntity<CbdcProblemResponse> handleNotFound(CbdcMvpException ex, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, ex.getCode(), ex.getMessage(), request);
    }

    @ExceptionHandler(InsufficientWalletBalanceException.class)
    public ResponseEntity<CbdcProblemResponse> handleInsufficientBalance(
        InsufficientWalletBalanceException ex,
        HttpServletRequest request
    ) {
        return problem(HttpStatusCode.valueOf(422), ex.getCode(), ex.getMessage(), request);
    }

    @ExceptionHandler({
        InvalidCbdcAmountException.class,
        MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class,
        MissingRequestHeaderException.class
    })
    public ResponseEntity<CbdcProblemResponse> handleBadRequest(Exception ex, HttpServletRequest request) {
        String code = ex instanceof CbdcMvpException cbdc ? cbdc.getCode() : "INVALID_REQUEST";
        return problem(HttpStatus.BAD_REQUEST, code, ex.getMessage(), request);
    }

    private static ResponseEntity<CbdcProblemResponse> problem(
        HttpStatusCode status,
        String code,
        String detail,
        HttpServletRequest request
    ) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        String title = resolved != null ? resolved.getReasonPhrase() : "Unprocessable Content";
        CbdcProblemResponse body = new CbdcProblemResponse(
            "https://api.amanahfi.ae/problems/" + code.toLowerCase(),
            title,
            status.value(),
            detail != null ? detail : title,
            request.getRequestURI(),
            code
        );
        return ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(body);
    }
}
