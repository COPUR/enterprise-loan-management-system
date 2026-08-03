package com.enterprise.openfinance.paymentinitiation.domain.port.in;

import com.enterprise.openfinance.paymentinitiation.domain.command.ExecutePaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;

public interface PaymentExecutionUseCase {

    PaymentTransaction execute(ExecutePaymentCommand command);
}
