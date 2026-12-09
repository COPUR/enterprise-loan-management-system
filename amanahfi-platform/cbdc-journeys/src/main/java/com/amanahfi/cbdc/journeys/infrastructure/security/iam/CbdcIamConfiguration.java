package com.amanahfi.cbdc.journeys.infrastructure.security.iam;

import com.amanahfi.cbdc.journeys.application.iam.CbdcAuthorizationService;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessPolicy;
import com.amanahfi.cbdc.journeys.domain.port.in.CbdcAuthorizationPort;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2SecurityProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.math.BigInteger;
import java.util.LinkedHashSet;

/** Wires the Keycloak IAM building blocks (ADR-019). */
@Configuration
@EnableConfigurationProperties(CbdcIamProperties.class)
public class CbdcIamConfiguration {

    @Bean
    public KeycloakRoleConverter keycloakRoleConverter(CbdcIamProperties props) {
        return new KeycloakRoleConverter(props.getResourceClientId());
    }

    @Bean
    public CbdcAccessPolicy cbdcAccessPolicy(CbdcIamProperties props) {
        return new CbdcAccessPolicy(BigInteger.valueOf(props.getStepUpThresholdMinor()),
                new LinkedHashSet<>(props.getStepUpAcrValues()));
    }

    @Bean
    public CbdcAuthorizationPort cbdcAuthorizationPort(CbdcAccessPolicy policy, CbdcWalletOwnershipPort ownershipPort) {
        return new CbdcAuthorizationService(policy, ownershipPort);
    }

    @Bean
    @ConditionalOnProperty(prefix = "amanahfi.cbdc.journeys.iam", name = "enabled", havingValue = "true")
    public JwtDecoder cbdcKeycloakJwtDecoder(CbdcIamProperties props, CbdcFapi2SecurityProperties security) {
        var errors = props.validationErrors(security.getExpectedIssuer(), security.getExpectedAudience());
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Invalid IAM configuration (see iam/keycloak/iam-config.sh): " + String.join("; ", errors));
        }
        return KeycloakJwtDecoderFactory.create(props, security.getExpectedIssuer(), security.getExpectedAudience());
    }
}
