package com.enterprise.openfinance.consentauthorization.infrastructure.scheduling;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables scheduling for the consent expiry sweep ({@code openfinance.consent.expiry-sweep.enabled}, on by
 * default). Every instance runs the sweep; the claim's {@code SKIP LOCKED} keeps their work disjoint.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        prefix = "openfinance.consent.expiry-sweep",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class ConsentSchedulingConfiguration {
}
