package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Fails application startup when a required security variable is missing or invalid.
 * All values are loaded from application.yml (env placeholders only) into {@link CbdcFapi2SecurityProperties}.
 */
@Configuration
public class CbdcSecurityConfigValidator implements InitializingBean {

    static final String IAM_ENABLED = "amanahfi.cbdc.journeys.iam.enabled";

    private final CbdcFapi2SecurityProperties properties;
    private final Environment environment;

    public CbdcSecurityConfigValidator(CbdcFapi2SecurityProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        if (properties.isFailFastOnMissingConfig()) {
            // ADR-019: with Keycloak IAM on, keys come from the realm JWKS (validated by CbdcIamProperties).
            properties.validateRequired(environment.getProperty(IAM_ENABLED, Boolean.class, false));
        }
    }
}
