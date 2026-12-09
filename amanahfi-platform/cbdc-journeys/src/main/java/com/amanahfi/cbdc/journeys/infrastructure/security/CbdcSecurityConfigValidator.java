package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Configuration;

/**
 * Fails application startup when a required security variable is missing or invalid.
 * All values are loaded from application.yml (env placeholders only) into {@link CbdcFapi2SecurityProperties}.
 */
@Configuration
public class CbdcSecurityConfigValidator implements InitializingBean {

    private final CbdcFapi2SecurityProperties properties;

    public CbdcSecurityConfigValidator(CbdcFapi2SecurityProperties properties) {
        this.properties = properties;
    }

    @Override
    public void afterPropertiesSet() {
        if (properties.isFailFastOnMissingConfig()) {
            properties.validateRequired();
        }
    }
}
