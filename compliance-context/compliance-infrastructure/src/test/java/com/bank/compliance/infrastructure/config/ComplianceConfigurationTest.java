package com.bank.compliance.infrastructure.config;

import com.bank.compliance.application.ComplianceScreeningService;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.Map;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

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
    void shouldBindEnvExecutorPropertiesAndResolvePrimaryBeansInSpringContext() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("testEnv", Map.of(
                    "COMPLIANCE_ASYNC_CORE_POOL_SIZE", "3",
                    "COMPLIANCE_ASYNC_MAX_POOL_SIZE", "6",
                    "COMPLIANCE_ASYNC_QUEUE_CAPACITY", "64"
            )));
            context.registerBean(ComplianceResultRepository.class, () -> mock(ComplianceResultRepository.class));
            context.register(ComplianceConfiguration.class);
            context.refresh();

            ThreadPoolTaskExecutor executor = context.getBean("complianceAsyncExecutor", ThreadPoolTaskExecutor.class);
            assertEquals(3, executor.getCorePoolSize());
            assertEquals(6, executor.getMaxPoolSize());
            assertEquals(64, executor.getQueueCapacity());
            assertNotNull(context.getBean(NonCriticalComplianceOffloadPort.class));
            assertNotNull(context.getBean(ComplianceScreeningService.class));
            executor.shutdown();
        }
    }
}
