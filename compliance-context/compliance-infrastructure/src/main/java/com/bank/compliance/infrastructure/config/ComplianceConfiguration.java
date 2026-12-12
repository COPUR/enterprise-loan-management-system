package com.bank.compliance.infrastructure.config;

import com.bank.compliance.application.ComplianceScreeningService;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.domain.service.TieredComplianceStrategy;
import com.bank.compliance.infrastructure.async.AsyncNonCriticalComplianceOffloadAdapter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@EnableAsync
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

    @Bean
    @Primary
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
}
