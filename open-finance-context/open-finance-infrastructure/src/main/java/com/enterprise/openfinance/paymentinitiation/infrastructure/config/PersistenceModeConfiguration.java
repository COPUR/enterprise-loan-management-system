package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Imported by every configuration that depends on open-finance.persistence.mode. */
@Configuration(proxyBeanMethods = false)
public class PersistenceModeConfiguration {

    @Bean
    public PersistenceProperties persistenceProperties(Environment environment) {
        return new PersistenceProperties(PersistenceMode.from(environment));
    }
}
