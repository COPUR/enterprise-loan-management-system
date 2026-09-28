package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Matches the durable persistence modes, {@code jdbc} and {@code jpa}, which both write the aggregate,
 * idempotency result and outbox fact in one PostgreSQL transaction and claim a durable inbox (HLD
 * § 8, § 13 and § 24). Only the payment aggregate adapter differs per mode.
 *
 * <p>In {@code jdbc} mode the outbox still uses the Spring Data JPA repository: Boot's
 * JpaTransactionManager is the single transaction manager and exposes the same JDBC connection to
 * JdbcTemplate, so the JDBC and JPA statements commit or roll back together.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@Documented
@ConditionalOnExpression("'${open-finance.persistence.mode:memory}' == 'jdbc' || "
        + "'${open-finance.persistence.mode:memory}' == 'jpa'")
public @interface ConditionalOnDurablePersistence {
}
