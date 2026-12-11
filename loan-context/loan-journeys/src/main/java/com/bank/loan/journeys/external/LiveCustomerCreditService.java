package com.bank.loan.journeys.external;

import com.bank.customer.application.CustomerManagementService;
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
    private final CustomerManagementService customerManagementService;

    public LiveCustomerCreditService(
            CustomerRepository customerRepository,
            CustomerManagementService customerManagementService) {
        this.customerRepository = customerRepository;
        this.customerManagementService = customerManagementService;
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
        customerManagementService.releaseCredit(customerId.getValue(), amount);
        return true;
    }

    @Override
    public Money getAvailableCredit(CustomerId customerId) {
        Customer customer = customerRepository.findById(customerId)
            .orElseThrow(() -> new CustomerNotFoundException("Customer not found: " + customerId.getValue()));
        return customer.getCreditProfile().getAvailableCredit();
    }
}
