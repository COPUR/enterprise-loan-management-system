package com.bank.parity.oracle;

import com.bank.shared.kernel.event.DomainEventPublisher;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The monolith's {@link DomainEventPublisher} lives in {@code com.bank.shared.kernel.event}, a package the
 * oracle does not scan (the monolith's own JPA adapters receive it from the context they boot in). The oracle
 * declares it here so {@link InMemoryCustomerRepository} can publish after save exactly as
 * {@code JpaCustomerRepository} does. Always on: this is monolith behaviour, not a parity endpoint.
 */
@Configuration
public class OracleEventPublishingConfiguration {

    @Bean
    DomainEventPublisher domainEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
        return new DomainEventPublisher(applicationEventPublisher);
    }
}
