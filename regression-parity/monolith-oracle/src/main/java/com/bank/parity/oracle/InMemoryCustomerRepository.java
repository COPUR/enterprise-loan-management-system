package com.bank.parity.oracle;

import com.bank.customer.domain.Customer;
import com.bank.customer.domain.CustomerRepository;
import com.bank.shared.kernel.domain.CustomerId;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stand-in for JpaCustomerRepository, which stops the context from starting ({@code Customer} is not a
 * managed type). Email lookups are exact, as the monolith's derived query would be.
 */
@Repository
public class InMemoryCustomerRepository implements CustomerRepository {

    private final Map<String, Customer> customers = new ConcurrentHashMap<>();

    @Override
    public Customer save(Customer customer) {
        customers.put(customer.getId().getValue(), customer);
        return customer;
    }

    @Override
    public Optional<Customer> findById(CustomerId customerId) {
        return Optional.ofNullable(customers.get(customerId.getValue()));
    }

    @Override
    public Optional<Customer> findByEmail(String email) {
        return customers.values().stream().filter(c -> c.getEmail().equals(email)).findFirst();
    }

    @Override
    public boolean existsById(CustomerId customerId) {
        return customers.containsKey(customerId.getValue());
    }

    @Override
    public boolean existsByEmail(String email) {
        return findByEmail(email).isPresent();
    }

    @Override
    public void deleteById(CustomerId customerId) {
        customers.remove(customerId.getValue());
    }
}
