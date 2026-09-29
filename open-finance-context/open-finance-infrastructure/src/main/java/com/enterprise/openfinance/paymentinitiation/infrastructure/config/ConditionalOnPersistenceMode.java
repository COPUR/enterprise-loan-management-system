package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.context.annotation.Conditional;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Matches when open-finance.persistence.mode, parsed by {@link PersistenceMode#from}, is one of the
 * given modes. Only an absent property is {@link PersistenceMode#MEMORY}; an empty, blank or unknown
 * value fails startup naming the key.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.ANNOTATION_TYPE})
@Documented
@Conditional(OnPersistenceModeCondition.class)
public @interface ConditionalOnPersistenceMode {

    PersistenceMode[] value();
}
