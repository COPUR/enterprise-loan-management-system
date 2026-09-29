package com.enterprise.openfinance.consentauthorization.infrastructure.config;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class TenancyPropertiesTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @Test
    void acceptsDeploymentTenantIdentifiers() {
        for (String tenant : new String[]{"TEST-LFI", "lfi.ae:bank-01", "LFI_001"}) {
            assertThat(validator.validate(new TenancyProperties(tenant))).as(tenant).isEmpty();
        }
    }

    @Test
    void rejectsValuesThatCouldCarryPersonalDataOrPlaceholders() {
        for (String tenant : new String[]{"ops@bank.example", "tenant/one", "${OPENFINANCE_CA_TENANT_ID}", " ", "",
                "x".repeat(121)}) {
            Set<ConstraintViolation<TenancyProperties>> violations = validator.validate(new TenancyProperties(tenant));
            assertThat(violations).as(tenant).isNotEmpty();
        }
        assertThat(validator.validate(new TenancyProperties(null))).isNotEmpty();
    }

    @Test
    void rejectsTheReservedDefaultTenant() {
        assertThat(validator.validate(new TenancyProperties("default"))).isNotEmpty();
        assertThat(validator.validate(new TenancyProperties("DEFAULT"))).isNotEmpty();
    }
}
