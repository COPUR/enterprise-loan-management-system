package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

/**
 * open-finance.persistence.mode, parsed in one place, so every condition and every mode-dependent
 * bean agree on the same value. Only an absent property is the sandbox ({@link #MEMORY}). A present
 * value must name a mode (case-insensitive, trimmed): an empty or blank value, for example an empty
 * environment override of a profile's durable mode, and an unknown value both fail startup naming
 * the key, instead of silently running a durable deployment in memory (XD-08(5), XD-12, UAE-C18).
 */
public enum PersistenceMode {

    /** Sandbox: in-memory aggregate, idempotency and no-op publisher. */
    MEMORY,

    /** JDBC aggregate adapter with the PostgreSQL outbox, inbox, idempotency and DLT audit. */
    JDBC,

    /** JPA aggregate adapter with the PostgreSQL outbox, inbox, idempotency and DLT audit. */
    JPA;

    public static final String PROPERTY = "open-finance.persistence.mode";

    private static final String SUPPORTED = "supported values are memory, jdbc and jpa";

    /** Both durable modes commit aggregate, idempotency result and outbox fact together (HLD 8). */
    public boolean isDurable() {
        return this != MEMORY;
    }

    /**
     * The configured mode. The raw value is read through Spring Boot's Binder (relaxed names such as
     * OPEN_FINANCE_PERSISTENCE_MODE, placeholders resolved), so absent and present-but-empty differ.
     */
    public static PersistenceMode from(Environment environment) {
        return parse(Binder.get(environment).bind(PROPERTY, Bindable.of(String.class)).orElse(null));
    }

    static PersistenceMode parse(String configured) {
        if (configured == null) {
            return MEMORY;
        }
        String name = configured.trim();
        if (name.isEmpty()) {
            throw new IllegalStateException(PROPERTY + " is set but empty; " + SUPPORTED
                    + ", and only an absent property selects the memory sandbox");
        }
        for (PersistenceMode mode : values()) {
            if (mode.name().equalsIgnoreCase(name)) {
                return mode;
            }
        }
        throw new IllegalStateException("Unsupported " + PROPERTY + "; " + SUPPORTED);
    }
}
