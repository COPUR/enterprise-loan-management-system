package com.bank.parity.openfinance;

import com.enterprise.openfinance.consent.infrastructure.rest.ConsentExceptionHandler;
import com.enterprise.openfinance.consent.infrastructure.rest.ConsentManagementController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The monolith's {@link ConsentExceptionHandler}, unchanged (its handler methods are inherited), but applied only to
 * the consent controller. See {@link OpenFinanceOracleApplication} for why the unscoped original is not scanned.
 */
@RestControllerAdvice(assignableTypes = ConsentManagementController.class)
public class ConsentOnlyExceptionHandler extends ConsentExceptionHandler {
}
