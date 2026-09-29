package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.event.PaymentSubmittedEvent;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.ConditionalOnPersistenceMode;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PersistenceMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnPersistenceMode(PersistenceMode.MEMORY)
public class NoOpPaymentEventAdapter implements PaymentEventPort {

    private static final Logger LOG = LoggerFactory.getLogger(NoOpPaymentEventAdapter.class);

    @Override
    public void publishSubmitted(PaymentSubmittedEvent event) {
        LOG.debug("Published payment event status={}", event.status());
    }
}
