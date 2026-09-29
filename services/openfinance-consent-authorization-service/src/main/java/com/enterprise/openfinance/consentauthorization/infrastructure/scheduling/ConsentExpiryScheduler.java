package com.enterprise.openfinance.consentauthorization.infrastructure.scheduling;

import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentExpiryUseCase;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.TenancyProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.observability.EventContextKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Runs the consent expiry sweep: each run expires due consents one transaction at a time until none is due or
 * {@code max-per-run} is reached, and the next run continues. A run acts for the deployment, so its event context
 * is the configured tenant and a fresh correlation id (XD-08); it never inherits a request's causation or trace.
 */
@Component
@ConditionalOnProperty(
        prefix = "openfinance.consent.expiry-sweep",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class ConsentExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(ConsentExpiryScheduler.class);

    private final ConsentExpiryUseCase consentExpiry;
    private final TenancyProperties tenancy;
    private final int maxPerRun;

    public ConsentExpiryScheduler(
            ConsentExpiryUseCase consentExpiry,
            TenancyProperties tenancy,
            @Value("${openfinance.consent.expiry-sweep.max-per-run:500}") int maxPerRun) {
        if (maxPerRun < 1) {
            throw new IllegalArgumentException("openfinance.consent.expiry-sweep.max-per-run must be at least 1");
        }
        this.consentExpiry = consentExpiry;
        this.tenancy = tenancy;
        this.maxPerRun = maxPerRun;
    }

    /**
     * @return the number of consents this run expired
     */
    @Scheduled(fixedDelayString = "${openfinance.consent.expiry-sweep.interval:PT1M}")
    public int sweep() {
        Map<String, String> previousContext = MDC.getCopyOfContextMap();
        MDC.remove(EventContextKeys.CAUSATION_ID);
        MDC.remove(EventContextKeys.TRACEPARENT);
        MDC.put(EventContextKeys.TENANT_ID, tenancy.tenantId());
        MDC.put(EventContextKeys.CORRELATION_ID, UUID.randomUUID().toString());
        int expired = 0;
        try {
            while (expired < maxPerRun && consentExpiry.expireNextDueConsent()) {
                expired++;
            }
        } catch (RuntimeException failure) {
            // Only the type: messages can carry consent or customer ids (DDD principles section 7, item 6).
            log.warn("Consent expiry sweep stopped after {} expiries ({}); the next run retries",
                    expired, failure.getClass().getName());
        } finally {
            if (expired > 0) {
                log.info("Consent expiry sweep expired {} consents", expired);
            }
            restore(previousContext);
        }
        return expired;
    }

    private static void restore(Map<String, String> previousContext) {
        if (previousContext == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(previousContext);
        }
    }
}
