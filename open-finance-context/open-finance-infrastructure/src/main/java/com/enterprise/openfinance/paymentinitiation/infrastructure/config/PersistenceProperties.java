package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import java.util.Objects;

/**
 * The persistence mode injected into mode-dependent beans (tenant binding, funds reservation,
 * Kafka persistence guard). It is created only by {@link PersistenceModeConfiguration} from
 * {@link PersistenceMode#from}, the same parser the adapter conditions use; it is not bound as
 * {@code @ConfigurationProperties}, whose enum conversion turns an empty value into the default.
 */
public record PersistenceProperties(PersistenceMode mode) {

    public PersistenceProperties {
        Objects.requireNonNull(mode, "mode");
    }
}
