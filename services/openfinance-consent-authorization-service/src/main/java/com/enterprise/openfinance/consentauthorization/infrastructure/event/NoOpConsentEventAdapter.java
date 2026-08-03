package com.enterprise.openfinance.consentauthorization.infrastructure.event;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentEventPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "openfinance.outbox", name = "enabled", havingValue = "false")
public class NoOpConsentEventAdapter implements ConsentEventPort {

    @Override
    public void publish(ConsentLifecycleEvent event) {
        // Explicitly disabled for isolated tests and local experiments only.
    }
}
