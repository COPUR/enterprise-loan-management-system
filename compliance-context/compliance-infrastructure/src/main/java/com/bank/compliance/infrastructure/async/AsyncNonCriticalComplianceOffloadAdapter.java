package com.bank.compliance.infrastructure.async;

import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Infrastructure adapter offloading non-critical compliance checks onto a bounded
 * executor while publishing domain events for asynchronous downstream consumers.
 */
public class AsyncNonCriticalComplianceOffloadAdapter implements NonCriticalComplianceOffloadPort {

    private static final Logger log = LoggerFactory.getLogger(AsyncNonCriticalComplianceOffloadAdapter.class);

    private final ApplicationEventPublisher eventPublisher;
    private final Executor executor;

    public AsyncNonCriticalComplianceOffloadAdapter(
            ApplicationEventPublisher eventPublisher,
            Executor executor
    ) {
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher is required");
        this.executor = Objects.requireNonNull(executor, "executor is required");
    }

    @Override
    public void offload(NonCriticalComplianceOffloadEvent event) {
        Objects.requireNonNull(event, "event is required");
        CompletableFuture.runAsync(() -> {
            log.info(
                    "Offloading non-critical compliance checks eventId={} txId={} tier={} traceparent={} checks={}",
                    event.eventId(),
                    event.transactionId(),
                    event.executionTier(),
                    event.traceparent(),
                    event.offloadedChecks()
            );
            eventPublisher.publishEvent(event);
        }, executor).exceptionally(ex -> {
            log.error(
                    "Failed async offload for compliance checks eventId={} txId={} traceparent={}",
                    event.eventId(),
                    event.transactionId(),
                    event.traceparent(),
                    ex
            );
            return null;
        });
    }
}
