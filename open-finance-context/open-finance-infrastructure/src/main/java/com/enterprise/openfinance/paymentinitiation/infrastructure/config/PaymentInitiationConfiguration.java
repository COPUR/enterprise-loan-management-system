package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentSettings;
import com.enterprise.openfinance.paymentinitiation.domain.service.PaymentStatusPolicy;
import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBinding;
import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBindingProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties({
        PaymentInitiationIdempotencyProperties.class,
        PaymentInitiationSecurityProperties.class,
        TenantBindingProperties.class
})
public class PaymentInitiationConfiguration {

    private static final String MEMORY = "memory";
    private static final String SANDBOX_TENANT = "default";

    @Bean
    public Clock paymentClock() {
        return Clock.systemUTC();
    }

    @Bean
    public PaymentSettings paymentSettings(PaymentInitiationIdempotencyProperties properties) {
        return new PaymentSettings(properties.getTtl());
    }

    @Bean
    public PaymentStatusPolicy paymentStatusPolicy() {
        return new PaymentStatusPolicy();
    }

    /**
     * Memory mode may run as the sandbox tenant; a durable mode must be bound to a real tenant,
     * so a release never stamps outbox events with 'default' or a caller-chosen value.
     */
    @Bean
    public TenantBinding tenantBinding(
            TenantBindingProperties properties,
            @Value("${open-finance.persistence.mode:memory}") String persistenceMode
    ) {
        String configured = properties.getId() == null ? "" : properties.getId().trim();
        if (MEMORY.equals(persistenceMode)) {
            return new TenantBinding(configured.isEmpty() ? SANDBOX_TENANT : configured);
        }
        if (configured.isEmpty() || SANDBOX_TENANT.equals(configured)) {
            throw new IllegalStateException(
                    "open-finance.tenant.id (OPF_TENANT_ID) is required when open-finance.persistence.mode is '"
                            + persistenceMode + "'; the sandbox tenant '" + SANDBOX_TENANT + "' is not allowed");
        }
        return new TenantBinding(configured);
    }
}
