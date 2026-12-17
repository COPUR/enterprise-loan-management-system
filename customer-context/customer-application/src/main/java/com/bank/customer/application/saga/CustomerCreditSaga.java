package com.bank.customer.application.saga;

import com.bank.customer.application.CustomerManagementService;
import com.bank.shared.kernel.event.LoanDisbursedEvent;
import com.bank.shared.kernel.event.LoanFullyPaidEvent;
import com.bank.shared.kernel.event.PaymentFailedEvent;
import com.bank.shared.kernel.domain.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Customer Credit Management Saga
 * 
 * Implements Saga Pattern for distributed credit management
 * Following Event-Driven Architecture (EDA) principles
 * 
 * Functional Requirements:
 * - FR-003: Automated credit limit management
 * - FR-004: Cross-context credit coordination
 */
@Component
public class CustomerCreditSaga {

    private static final Logger log = LoggerFactory.getLogger(CustomerCreditSaga.class);
    
    private final CustomerManagementService customerService;
    
    public CustomerCreditSaga(CustomerManagementService customerService) {
        this.customerService = customerService;
    }
    
    /**
     * Handle loan disbursement - reserve customer credit
     */
    public void handleLoanDisbursed(LoanDisbursedEvent event) {
        customerService.reserveCredit(
            event.getCustomerId().getValue(),
            event.getPrincipalAmount()
        );
        log.info("Reserved credit for customer {} after loan {} disbursement",
            event.getCustomerId().getValue(), event.getLoanId());
    }
    
    /**
     * Handle loan fully paid - release reserved credit
     */
    public void handleLoanFullyPaid(LoanFullyPaidEvent event) {
        if (event.getReleasedAmount() != null) {
            customerService.releaseCredit(
                event.getCustomerId().getValue(),
                event.getReleasedAmount()
            );
            log.info("Released credit {} for customer {} after loan {} full repayment",
                event.getReleasedAmount(), event.getCustomerId().getValue(), event.getLoanId());
            return;
        }
        log.info("Loan {} fully paid for customer {}; awaiting amount-bearing release contract",
            event.getLoanId(), event.getCustomerId().getValue());
    }
    
    /**
     * Handle payment failure - potential credit adjustment
     */
    public void handlePaymentFailed(PaymentFailedEvent event) {
        // Business Logic: When a payment fails, we might need to:
        // 1. Check if it's a loan payment
        // 2. Update customer risk profile
        // 3. Potentially adjust credit limits
        
        log.warn("Payment {} failed for customer {}: {}",
            event.getPaymentId(), event.getCustomerId().getValue(), event.getFailureReason());
        
        // This could trigger:
        // - Risk assessment updates
        // - Credit limit reviews
        // - Customer notifications
    }
    
    /**
     * Compensating transaction for failed credit operations
     */
    public void compensateFailedCreditReservation(String customerId, Money amount, String reason) {
        customerService.releaseCredit(customerId, amount);
        log.info("Compensated credit reservation for customer {} because {}", customerId, reason);
    }
}
