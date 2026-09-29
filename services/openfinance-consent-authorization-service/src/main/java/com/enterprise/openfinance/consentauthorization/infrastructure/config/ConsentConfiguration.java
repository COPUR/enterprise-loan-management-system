package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import com.enterprise.openfinance.consentauthorization.application.PkceSettings;
import com.enterprise.openfinance.consentauthorization.infrastructure.security.SoftHsmProperties;
import com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.config.InternalSecurityProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.security.SecureRandom;
import java.time.Clock;

@Configuration
@EnableConfigurationProperties({
        OAuth2PkceProperties.class,
        SoftHsmProperties.class,
        InternalSecurityProperties.class,
        ResourceServerAccessProperties.class,
        TenancyProperties.class
})
public class ConsentConfiguration {

    @Bean
    public Clock consentClock() {
        return Clock.systemUTC();
    }

    @Bean
    public SecureRandom secureRandom() {
        return new SecureRandom();
    }

    /**
     * Adapts the bound embedded-AS properties to the settings the application service owns.
     */
    @Bean
    @ConditionalOnProperty(
            prefix = "openfinance.security.oauth2",
            name = "embedded-authorization-server-enabled",
            havingValue = "true")
    public PkceSettings pkceSettings(OAuth2PkceProperties properties) {
        return new PkceSettings(properties.getAuthorizationCodeTtl(), properties.getAccessTokenTtl());
    }
}
