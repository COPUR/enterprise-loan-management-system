package com.bank.compliance.infrastructure.config;

import com.bank.compliance.application.ComplianceScreeningService;
import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.port.in.ComplianceScreeningUseCase;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadOutbox;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.infrastructure.async.NonCriticalComplianceOffloadConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ComplianceConfigurationTest {

    private final ComplianceConfiguration configuration = new ComplianceConfiguration();

    @Test
    void shouldCreateComplianceRuleServiceBean() {
        ComplianceRuleService service = configuration.complianceRuleService();

        assertNotNull(service);
    }

    @Test
    void shouldCreateComplianceScreeningServiceBean() {
        ComplianceRuleService ruleService = configuration.complianceRuleService();
        ComplianceResultRepository repository = mock(ComplianceResultRepository.class);

        ComplianceScreeningService service = configuration.complianceScreeningService(ruleService, repository);

        assertNotNull(service);
    }

    @Test
    void shouldCreateTieredComplianceBeansWithEnvConfiguredExecutor() {
        var ruleService = configuration.complianceRuleService();
        var strategy = configuration.tieredComplianceStrategy(ruleService);
        var repository = mock(ComplianceResultRepository.class);
        var publisher = mock(org.springframework.context.ApplicationEventPublisher.class);
        var executor = configuration.complianceAsyncExecutor(2, 4, 32);
        var offloadPort = configuration.nonCriticalComplianceOffloadPort(publisher, executor);

        ComplianceScreeningService tieredService = configuration.tieredComplianceScreeningService(
                ruleService, repository, strategy, offloadPort);

        assertNotNull(tieredService);
        if (executor instanceof org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor pool) {
            pool.shutdown();
        }
    }

    @Test
    void shouldBindEnvExecutorPropertiesAndResolvePrimaryBeansInSpringContext() throws Exception {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("testEnv", Map.of(
                    "COMPLIANCE_ASYNC_CORE_POOL_SIZE", "3",
                    "COMPLIANCE_ASYNC_MAX_POOL_SIZE", "6",
                    "COMPLIANCE_ASYNC_QUEUE_CAPACITY", "64"
            )));
            context.registerBean(ComplianceResultRepository.class, () -> {
                ComplianceResultRepository repo = mock(ComplianceResultRepository.class);
                when(repo.findByTransactionId(any())).thenReturn(Optional.empty());
                when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
                return repo;
            });
            context.register(ComplianceConfiguration.class);
            context.refresh();

            ThreadPoolTaskExecutor executor = context.getBean("complianceAsyncExecutor", ThreadPoolTaskExecutor.class);
            assertEquals(3, executor.getCorePoolSize());
            assertEquals(6, executor.getMaxPoolSize());
            assertEquals(64, executor.getQueueCapacity());
            assertNotNull(context.getBean(NonCriticalComplianceOffloadPort.class));
            assertNotNull(context.getBean(NonCriticalComplianceOffloadOutbox.class));
            assertNotNull(context.getBean(NonCriticalComplianceOffloadConsumer.class));
            ComplianceScreeningUseCase useCase = context.getBean(ComplianceScreeningUseCase.class);
            var outcome = useCase.screenTiered(
                    new ComplianceScreeningCommand("TX-CTX-1", "C-CTX", new BigDecimal("500"), false, true, false),
                    "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
            );
            assertEquals(ComplianceDecision.PASS, outcome.result().getDecision());
            assertTrue(outcome.asyncOffloaded());

            NonCriticalComplianceOffloadConsumer consumer = context.getBean(NonCriticalComplianceOffloadConsumer.class);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (consumer.processedChecksForTransaction("TX-CTX-1").isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(2, consumer.processedChecksForTransaction("TX-CTX-1").size());
            executor.shutdown();
        }
    }
}
