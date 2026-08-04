package com.bank.customer.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface CustomerOutboxJpaRepository extends JpaRepository<CustomerOutboxEntity, UUID> {
}
