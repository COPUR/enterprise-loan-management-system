package com.enterprise.openfinance.paymentinitiation.application;

import com.enterprise.openfinance.paymentinitiation.domain.command.ExecutePaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentExecutionContractException;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentExecutionUseCase;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class PaymentExecutionService implements PaymentExecutionUseCase {

    private final PaymentTransactionPort paymentTransactions;
    private final Clock clock;

    public PaymentExecutionService(PaymentTransactionPort paymentTransactions, Clock clock) {
        this.paymentTransactions = paymentTransactions;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentTransaction execute(ExecutePaymentCommand command) {
        PaymentTransaction payment = paymentTransactions.findByPaymentId(command.paymentId())
                .orElseThrow(() -> new IllegalStateException("Payment is not available for execution"));

        if (payment.amount().compareTo(command.amount()) != 0 ||
                !payment.currency().equals(command.currency())) {
            throw new PaymentExecutionContractException("Execution command does not match the payment");
        }

        // Completion is stamped by this service's clock (HLD 17); requestedAt is producer time.
        PaymentTransaction completed = payment.markExecutionCompleted(Instant.now(clock));
        if (completed == payment) {
            return payment;
        }
        return paymentTransactions.save(completed);
    }
}
