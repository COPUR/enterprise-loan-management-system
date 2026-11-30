package com.bank.customer.infrastructure.persistence;

import com.bank.customer.domain.Customer;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class JpaCustomerRepositoryTest {

    @Mock
    private JpaCustomerRepository.SpringDataCustomerRepository springDataRepository;

    @Mock
    private TransactionalCustomerOutboxWriter outboxWriter;

    @Test
    void saveShouldAppendOutboxAndClearDomainEventsWhenPresent() {
        Customer customer = sampleCustomer("CUST-REPO-001", "repo1@example.com");
        when(springDataRepository.findByCustomerId("CUST-REPO-001")).thenReturn(Optional.empty());

        JpaCustomerRepository repository = new JpaCustomerRepository(springDataRepository, outboxWriter);
        Customer saved = repository.save(customer);

        assertThat(saved).isSameAs(customer);
        verify(springDataRepository).saveAndFlush(any(CustomerJpaEntity.class));
        verify(outboxWriter).append(any(CustomerId.class), any());
        assertThat(customer.hasUnpublishedEvents()).isFalse();
    }

    @Test
    void saveShouldNotPublishWhenNoDomainEvents() {
        Customer customer = sampleCustomer("CUST-REPO-002", "repo2@example.com");
        customer.clearDomainEvents();
        when(springDataRepository.findByCustomerId("CUST-REPO-002")).thenReturn(Optional.empty());

        JpaCustomerRepository repository = new JpaCustomerRepository(springDataRepository, outboxWriter);
        repository.save(customer);

        verify(outboxWriter, never()).append(any(), any());
    }

    @Test
    void saveShouldRetainEventsWhenOutboxAppendFails() {
        Customer customer = sampleCustomer("CUST-REPO-006", "repo6@example.com");
        when(springDataRepository.findByCustomerId("CUST-REPO-006")).thenReturn(Optional.empty());
        doThrow(new RuntimeException("outbox unavailable")).when(outboxWriter).append(any(), any());
        JpaCustomerRepository repository = new JpaCustomerRepository(springDataRepository, outboxWriter);

        assertThatThrownBy(() -> repository.save(customer))
            .isInstanceOf(RuntimeException.class)
            .hasMessage("outbox unavailable");
        assertThat(customer.hasUnpublishedEvents()).isTrue();
    }

    @Test
    void queryOperationsShouldDelegateToSpringDataRepository() {
        Customer customer = sampleCustomer("CUST-REPO-003", "repo3@example.com");
        CustomerJpaEntity entity = CustomerJpaEntity.fromDomain(customer);
        when(springDataRepository.findByCustomerId("CUST-REPO-003")).thenReturn(Optional.of(entity));
        when(springDataRepository.findByEmail("repo3@example.com")).thenReturn(Optional.of(entity));
        when(springDataRepository.existsByCustomerId("CUST-REPO-003")).thenReturn(true);
        when(springDataRepository.existsByEmail("repo3@example.com")).thenReturn(true);
        when(springDataRepository.findByStatus("ACTIVE")).thenReturn(List.of(entity));
        when(springDataRepository.findHighValueCustomers(new BigDecimal("5000.00"))).thenReturn(List.of(entity));

        JpaCustomerRepository repository = new JpaCustomerRepository(springDataRepository, outboxWriter);

        assertThat(repository.findById(CustomerId.of("CUST-REPO-003"))).hasValueSatisfying(found ->
            assertThat(found.getId()).isEqualTo(customer.getId()));
        assertThat(repository.findByEmail("repo3@example.com")).hasValueSatisfying(found ->
            assertThat(found.getEmail()).isEqualTo(customer.getEmail()));
        assertThat(repository.existsById(CustomerId.of("CUST-REPO-003"))).isTrue();
        assertThat(repository.existsByEmail("repo3@example.com")).isTrue();
        assertThat(repository.findByStatus("ACTIVE")).extracting(Customer::getId).containsExactly(customer.getId());
        assertThat(repository.findHighValueCustomers(new BigDecimal("5000.00")))
            .extracting(Customer::getId).containsExactly(customer.getId());
    }

    @Test
    void deleteByIdShouldDeleteWhenCustomerExists() {
        Customer customer = sampleCustomer("CUST-REPO-004", "repo4@example.com");
        CustomerJpaEntity entity = CustomerJpaEntity.fromDomain(customer);
        when(springDataRepository.findByCustomerId("CUST-REPO-004")).thenReturn(Optional.of(entity));

        JpaCustomerRepository repository = new JpaCustomerRepository(springDataRepository, outboxWriter);
        repository.deleteById(CustomerId.of("CUST-REPO-004"));

        verify(springDataRepository).delete(entity);
    }

    @Test
    void deleteByIdShouldIgnoreWhenCustomerDoesNotExist() {
        when(springDataRepository.findByCustomerId("CUST-REPO-005")).thenReturn(Optional.empty());

        JpaCustomerRepository repository = new JpaCustomerRepository(springDataRepository, outboxWriter);
        repository.deleteById(CustomerId.of("CUST-REPO-005"));

        verify(springDataRepository, never()).delete(any(CustomerJpaEntity.class));
    }

    private static Customer sampleCustomer(String id, String email) {
        return Customer.create(
            CustomerId.of(id),
            "Ali",
            "Sample",
            email,
            "+971500000001",
            Money.aed(new BigDecimal("10000.00"))
        );
    }
}
