package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

/**
 * open-finance.persistence.mode, parsed in one place. Spring Boot binds enums case-insensitively and
 * rejects any other value with the property name, so every condition and every mode-dependent bean
 * agree on the same value, and an unknown mode fails startup instead of wiring half an adapter set.
 */
public enum PersistenceMode {

    /** Sandbox: in-memory aggregate, idempotency and no-op publisher. */
    MEMORY,

    /** JDBC aggregate adapter with the PostgreSQL outbox, inbox, idempotency and DLT audit. */
    JDBC,

    /** JPA aggregate adapter with the PostgreSQL outbox, inbox, idempotency and DLT audit. */
    JPA;

    public static final String PROPERTY = "open-finance.persistence.mode";

    /** Both durable modes commit aggregate, idempotency result and outbox fact together (HLD 8). */
    public boolean isDurable() {
        return this != MEMORY;
    }

    /** The configured mode, MEMORY when absent; an unknown value throws a binding error naming the key. */
    public static PersistenceMode from(Environment environment) {
        return Binder.get(environment).bind(PROPERTY, Bindable.of(PersistenceMode.class)).orElse(MEMORY);
    }
}
