package com.bank.loan.journeys.external;

import com.bank.customer.application.CustomerNotFoundException;
import com.bank.customer.domain.Customer;
import com.bank.customer.domain.CustomerRepository;
import com.bank.loan.application.CustomerCreditService;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class LiveCustomerCreditService implements CustomerCreditService {

    private final CustomerRepository customerRepository;

    public LiveCustomerCreditService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    @Override
    public boolean hasAvailableCredit(CustomerId customerId, Money amount) {
        return getAvailableCredit(customerId).getAmount().compareTo(amount.getAmount()) >= 0;
    }

    @Override
    public boolean reserveCredit(CustomerId customerId, Money amount) {
        return hasAvailableCredit(customerId, amount);
    }

    @Override
    public boolean releaseCredit(CustomerId customerId, Money amount) {
        // Released asynchronously via evt.ln.loan.fully-paid.v1 -> CustomerCreditSaga
        return true;
    }

    @Override
    public Money getAvailableCredit(CustomerId customerId) {
        Customer customer = customerRepository.findById(customerId)
            .orElseThrow(() -> new CustomerNotFoundException("Customer not found: " + customerId.getValue()));
        return customer.getCreditProfile().getAvailableCredit();
    }
}
