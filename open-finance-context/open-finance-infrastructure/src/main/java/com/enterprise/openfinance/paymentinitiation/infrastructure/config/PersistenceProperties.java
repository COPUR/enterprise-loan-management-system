package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** The typed open-finance.persistence settings injected into mode-dependent beans. */
@ConfigurationProperties(prefix = "open-finance.persistence")
public record PersistenceProperties(@DefaultValue("memory") PersistenceMode mode) {
}
