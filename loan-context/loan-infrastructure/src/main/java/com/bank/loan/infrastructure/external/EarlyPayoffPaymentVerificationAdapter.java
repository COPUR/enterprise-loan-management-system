package com.bank.loan.infrastructure.external;

import com.bank.loan.application.EarlyPayoffPaymentVerificationService;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.VerifiedEarlyPayoffPayment;
import com.bank.shared.kernel.domain.CustomerId;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Infrastructure adapter verifying settled early payoff payment records (fail-closed) and preventing replay.
 */
@Component
public class EarlyPayoffPaymentVerificationAdapter implements EarlyPayoffPaymentVerificationService {

    private final ConcurrentHashMap<String, VerifiedEarlyPayoffPayment> registeredPayments = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, LoanId> consumedPayments = new ConcurrentHashMap<>();

    public void registerPayment(VerifiedEarlyPayoffPayment payment) {
        Objects.requireNonNull(payment, "Verified payment cannot be null");
        if (payment.paymentReference() == null || payment.paymentReference().isBlank()) {
            throw new IllegalArgumentException("Payment reference cannot be blank");
        }
        registeredPayments.put(payment.paymentReference().trim(), payment);
    }

    @Override
    public Optional<VerifiedEarlyPayoffPayment> findCompletedPayment(
            String paymentReference,
            LoanId loanId,
            CustomerId customerId) {
        if (paymentReference == null || paymentReference.isBlank() || loanId == null || customerId == null) {
            return Optional.empty();
        }
        String normalizedRef = paymentReference.trim();
        if (consumedPayments.containsKey(normalizedRef)) {
            return Optional.empty();
        }
        VerifiedEarlyPayoffPayment payment = registeredPayments.get(normalizedRef);
        if (payment == null
                || !payment.completed()
                || !loanId.equals(payment.loanId())
                || !customerId.equals(payment.customerId())) {
            return Optional.empty();
        }
        return Optional.of(payment);
    }

    @Override
    public void markPaymentConsumed(String paymentReference, LoanId loanId) {
        if (paymentReference == null || paymentReference.isBlank() || loanId == null) {
            throw new IllegalArgumentException("Payment reference and loan ID are required");
        }
        String normalizedRef = paymentReference.trim();
        LoanId existing = consumedPayments.putIfAbsent(normalizedRef, loanId);
        if (existing != null) {
            throw new IllegalStateException("Payment reference has already been consumed: " + normalizedRef);
        }
    }
}
