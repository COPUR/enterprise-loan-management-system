package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.infrastructure.config.ConditionalOnDurablePersistence;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Component
@ConditionalOnDurablePersistence
public class IdempotentKafkaMessageExecutor {

    private final JdbcEventInbox inbox;
    private final Clock clock;

    public IdempotentKafkaMessageExecutor(JdbcEventInbox inbox, Clock clock) {
        this.inbox = inbox;
        this.clock = clock;
    }

    @Transactional
    public boolean execute(String eventId, String consumerGroup, Runnable businessEffect) {
        if (!inbox.claim(eventId, consumerGroup, Instant.now(clock))) {
            return false;
        }
        businessEffect.run();
        return true;
    }
}
