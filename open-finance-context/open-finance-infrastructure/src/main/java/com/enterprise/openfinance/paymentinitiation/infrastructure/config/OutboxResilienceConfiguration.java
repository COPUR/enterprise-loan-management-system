package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
public class OutboxResilienceConfiguration {
}
