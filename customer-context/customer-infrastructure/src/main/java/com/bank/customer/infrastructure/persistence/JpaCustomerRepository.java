package com.bank.customer.infrastructure.persistence;

import com.bank.customer.domain.Customer;
import com.bank.customer.domain.CustomerRepository;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * JPA implementation of CustomerRepository
 * 
 * Implements Hexagonal Architecture - Infrastructure adapter for persistence
 * Persists aggregates and their outbox events in the caller's transaction.
 */
@Repository
public class JpaCustomerRepository implements CustomerRepository {
    
    private final SpringDataCustomerRepository springDataRepository;
    private final TransactionalCustomerOutboxWriter outboxWriter;
    
    public JpaCustomerRepository(SpringDataCustomerRepository springDataRepository, 
                                 TransactionalCustomerOutboxWriter outboxWriter) {
        this.springDataRepository = springDataRepository;
        this.outboxWriter = outboxWriter;
    }
    
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Customer save(Customer customer) {
        List<DomainEvent> pendingEvents = List.copyOf(customer.getDomainEvents());
        CustomerJpaEntity entity = springDataRepository.findByCustomerId(customer.getId().getValue())
            .map(existing -> {
                existing.updateFromDomain(customer);
                return existing;
            })
            .orElseGet(() -> CustomerJpaEntity.fromDomain(customer));

        springDataRepository.saveAndFlush(entity);
        if (!pendingEvents.isEmpty()) {
            outboxWriter.append(customer.getId(), pendingEvents);
            customer.clearDomainEvents();
        }

        return customer;
    }
    
    @Override
    public Optional<Customer> findById(CustomerId customerId) {
        return springDataRepository.findByCustomerId(customerId.getValue()).map(CustomerJpaEntity::toDomain);
    }
    
    @Override
    public Optional<Customer> findByEmail(String email) {
        return springDataRepository.findByEmail(email).map(CustomerJpaEntity::toDomain);
    }
    
    @Override
    public boolean existsByEmail(String email) {
        return springDataRepository.existsByEmail(email);
    }

    @Override
    public boolean existsById(CustomerId customerId) {
        return springDataRepository.existsByCustomerId(customerId.getValue());
    }
    
    public List<Customer> findByStatus(String status) {
        return springDataRepository.findByStatus(status).stream().map(CustomerJpaEntity::toDomain).toList();
    }
    
    public void delete(Customer customer) {
        springDataRepository.findByCustomerId(customer.getId().getValue())
            .ifPresent(springDataRepository::delete);
    }

    @Override
    public void deleteById(CustomerId customerId) {
        springDataRepository.findByCustomerId(customerId.getValue())
            .ifPresent(springDataRepository::delete);
    }

    public List<Customer> findHighValueCustomers(java.math.BigDecimal minimumCreditLimit) {
        return springDataRepository.findHighValueCustomers(minimumCreditLimit).stream()
            .map(CustomerJpaEntity::toDomain)
            .toList();
    }
    
    /**
     * Spring Data JPA Repository interface
     */
    interface SpringDataCustomerRepository extends JpaRepository<CustomerJpaEntity, Long> {
        
        Optional<CustomerJpaEntity> findByCustomerId(String customerId);
        
        Optional<CustomerJpaEntity> findByEmail(String email);
        
        boolean existsByEmail(String email);

        boolean existsByCustomerId(String customerId);
        
        List<CustomerJpaEntity> findByStatus(String status);
        
        @Query("SELECT c FROM CustomerJpaEntity c WHERE c.creditLimit >= :minimumLimit")
        List<CustomerJpaEntity> findHighValueCustomers(@Param("minimumLimit") java.math.BigDecimal minimumLimit);
    }
}
