package com.enterprise.openfinance.consentauthorization.application;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentExpiryUseCase;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentEventPort;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class ConsentExpiryService implements ConsentExpiryUseCase {

    private final ConsentStore consentStore;
    private final ConsentEventPort consentEventPort;
    private final Clock clock;

    public ConsentExpiryService(ConsentStore consentStore, ConsentEventPort consentEventPort, Clock clock) {
        this.consentStore = consentStore;
        this.consentEventPort = consentEventPort;
        this.clock = clock;
    }

    /**
     * Claims one due consent (a concurrent sweeper skips it), records EXPIRED and appends the deterministic fact,
     * whose time is the expiry instant, so a retry or another instance can never add a second one.
     */
    @Override
    @Transactional
    public boolean expireNextDueConsent() {
        // Expiry instants are stored with microsecond precision; comparing at the same precision keeps the
        // database claim and the aggregate's own due check in agreement.
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        return consentStore.claimNextDueForExpiry(now)
                .filter(consent -> consent.expireIfDue(now))
                .map(consent -> {
                    Consent saved = consentStore.save(consent);
                    consentEventPort.publish(ConsentLifecycleEvent.expired(saved));
                    return true;
                })
                .orElse(false);
    }
}
