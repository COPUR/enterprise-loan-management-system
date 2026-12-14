package com.bank.compliance.infrastructure.config;

import com.bank.compliance.application.ComplianceScreeningService;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadOutbox;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.domain.service.TieredComplianceStrategy;
import com.bank.compliance.infrastructure.async.AsyncNonCriticalComplianceOffloadAdapter;
import com.bank.compliance.infrastructure.async.InMemoryNonCriticalComplianceOffloadOutbox;
import com.bank.compliance.infrastructure.async.NonCriticalComplianceOffloadConsumer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
public class ComplianceConfiguration {

    @Bean
    ComplianceRuleService complianceRuleService() {
        return new ComplianceRuleService();
    }

    @Bean
    TieredComplianceStrategy tieredComplianceStrategy(ComplianceRuleService complianceRuleService) {
        return new TieredComplianceStrategy(complianceRuleService);
    }

    @Bean(name = "complianceAsyncExecutor")
    Executor complianceAsyncExecutor(
            @Value("${COMPLIANCE_ASYNC_CORE_POOL_SIZE:2}") int corePoolSize,
            @Value("${COMPLIANCE_ASYNC_MAX_POOL_SIZE:4}") int maxPoolSize,
            @Value("${COMPLIANCE_ASYNC_QUEUE_CAPACITY:128}") int queueCapacity
    ) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("compliance-offload-");
        executor.initialize();
        return executor;
    }

    @Bean
    NonCriticalComplianceOffloadOutbox nonCriticalComplianceOffloadOutbox() {
        return new InMemoryNonCriticalComplianceOffloadOutbox();
    }

    @Bean
    NonCriticalComplianceOffloadConsumer nonCriticalComplianceOffloadConsumer() {
        return new NonCriticalComplianceOffloadConsumer();
    }

    @Bean
    NonCriticalComplianceOffloadPort nonCriticalComplianceOffloadPort(
            ApplicationEventPublisher eventPublisher,
            @Qualifier("complianceAsyncExecutor") Executor complianceAsyncExecutor
    ) {
        return new AsyncNonCriticalComplianceOffloadAdapter(eventPublisher, complianceAsyncExecutor);
    }

    ComplianceScreeningService complianceScreeningService(
            ComplianceRuleService complianceRuleService,
            ComplianceResultRepository complianceResultRepository
    ) {
        return new ComplianceScreeningService(complianceRuleService, complianceResultRepository);
    }

    ComplianceScreeningService tieredComplianceScreeningService(
            ComplianceRuleService complianceRuleService,
            ComplianceResultRepository complianceResultRepository,
            TieredComplianceStrategy tieredComplianceStrategy,
            NonCriticalComplianceOffloadPort nonCriticalComplianceOffloadPort
    ) {
        return new ComplianceScreeningService(
                complianceRuleService,
                complianceResultRepository,
                tieredComplianceStrategy,
                nonCriticalComplianceOffloadPort
        );
    }

    @Bean
    @Primary
    ComplianceScreeningService tieredComplianceScreeningService(
            ComplianceRuleService complianceRuleService,
            ComplianceResultRepository complianceResultRepository,
            TieredComplianceStrategy tieredComplianceStrategy,
            NonCriticalComplianceOffloadPort nonCriticalComplianceOffloadPort,
            NonCriticalComplianceOffloadOutbox nonCriticalComplianceOffloadOutbox
    ) {
        return new ComplianceScreeningService(
                complianceRuleService,
                complianceResultRepository,
                tieredComplianceStrategy,
                nonCriticalComplianceOffloadPort,
                nonCriticalComplianceOffloadOutbox
        );
    }
}
