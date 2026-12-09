package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2SecurityProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcSecurityConfigValidator;
import com.amanahfi.cbdc.journeys.infrastructure.security.iam.CbdcIamConfiguration;
import com.amanahfi.cbdc.journeys.infrastructure.security.iam.CbdcIamProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests: the Spring side of the config loader fails fast on missing or invalid IAM settings. */
class CbdcIamStartupValidationTest {

    @Configuration
    @EnableConfigurationProperties(CbdcFapi2SecurityProperties.class)
    static class Support {
        @Bean
        CbdcWalletOwnershipPort ownershipPort() {
            return walletId -> Optional.empty();
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Support.class, CbdcIamConfiguration.class);

    @Test
    void enabledWithoutIssuerFailsAndNamesTheVariable() {
        runner.withPropertyValues("amanahfi.cbdc.journeys.iam.enabled=true",
                        "amanahfi.cbdc.journeys.security.expected-audience=cbdc-wallet-api")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause()
                            .hasMessageContaining("CBDC_JOURNEYS_JWT_ISSUER").hasMessageContaining("CBDC_IAM_ISSUER_URI");
                });
    }

    @Test
    void enabledWithoutAudienceFails() {
        runner.withPropertyValues("amanahfi.cbdc.journeys.iam.enabled=true",
                        "amanahfi.cbdc.journeys.iam.issuer-uri=https://iam.cbdc.test/realms/cbdc",
                        "amanahfi.cbdc.journeys.security.expected-issuer=https://iam.cbdc.test/realms/cbdc")
                .run(ctx -> assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("CBDC_JOURNEYS_JWT_AUDIENCE"));
    }

    @Test
    void enabledWithCompleteConfigStartsWithKeycloakDecoder() {
        runner.withPropertyValues("amanahfi.cbdc.journeys.iam.enabled=true",
                        "amanahfi.cbdc.journeys.iam.issuer-uri=https://iam.cbdc.test/realms/cbdc",
                        "amanahfi.cbdc.journeys.security.expected-issuer=https://iam.cbdc.test/realms/cbdc",
                        "amanahfi.cbdc.journeys.security.expected-audience=cbdc-wallet-api")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(JwtDecoder.class);
                });
    }

    @Test
    void disabledNeedsNothingAndHasNoKeycloakDecoder() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).doesNotHaveBean(JwtDecoder.class);
        });
    }

    @Test
    void validationListsEveryProblem() {
        CbdcIamProperties p = new CbdcIamProperties();
        p.setResourceClientId(" ");
        p.setStepUpThresholdMinor(-1);
        p.setStepUpAcrValues(List.of());
        p.setAllowedAlgorithms(List.of("RS256", "HS256"));
        List<String> errors = p.validationErrors("", "");
        assertThat(errors).hasSize(6);
        assertThat(String.join("\n", errors)).contains("CBDC_IAM_API_CLIENT_ID").contains("CBDC_IAM_STEP_UP_THRESHOLD_MINOR")
                .contains("CBDC_IAM_STEP_UP_ACR_VALUES").contains("CBDC_IAM_ALLOWED_ALGORITHMS")
                .contains("CBDC_JOURNEYS_JWT_ISSUER").contains("CBDC_JOURNEYS_JWT_AUDIENCE");
        CbdcIamProperties ok = new CbdcIamProperties();
        ok.setIssuerUri("https://iam.cbdc.test/realms/cbdc");
        assertThat(ok.validationErrors("https://iam.cbdc.test/realms/cbdc", "cbdc-wallet-api")).isEmpty();
        ok.setStepUpAcrValues(List.of("loa1"));
        assertThat(ok.validationErrors("https://iam.cbdc.test/realms/cbdc", "cbdc-wallet-api")).singleElement()
                .asString().contains("loa1");
    }

    /** #160 fail-fast validator: static SPKI keys are required only when Keycloak JWKS (IAM) is off. */
    @Test
    void keycloakJwksReplacesStaticKeysInTheFailFastValidator() {
        ApplicationContextRunner withValidator = runner.withUserConfiguration(CbdcSecurityConfigValidator.class);
        withValidator.withPropertyValues("amanahfi.cbdc.journeys.iam.enabled=true",
                        "amanahfi.cbdc.journeys.iam.issuer-uri=https://iam.cbdc.test/realms/cbdc",
                        "amanahfi.cbdc.journeys.security.expected-issuer=https://iam.cbdc.test/realms/cbdc",
                        "amanahfi.cbdc.journeys.security.expected-audience=cbdc-wallet-api")
                .run(ctx -> assertThat(ctx).hasNotFailed());
        withValidator.withPropertyValues(
                        "amanahfi.cbdc.journeys.security.expected-issuer=https://iam.cbdc.test/realms/cbdc",
                        "amanahfi.cbdc.journeys.security.expected-audience=cbdc-wallet-api")
                .run(ctx -> assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("CBDC_JWT_PUBLIC_KEY_SPKI"));
    }

    /** One role source: the #160 role mapper's client must be the IAM API client, or startup fails. */
    @Test
    void roleClientMustMatchTheIamApiClient() {
        CbdcIamProperties p = new CbdcIamProperties();
        p.setIssuerUri("https://iam.cbdc.test/realms/cbdc");
        String iss = "https://iam.cbdc.test/realms/cbdc";
        assertThat(p.validationErrors(iss, "cbdc-wallet-api", "cbdc-wallet-api")).isEmpty();
        assertThat(p.validationErrors(iss, "cbdc-wallet-api", "other-client")).singleElement().asString()
                .contains("CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID").contains("CBDC_IAM_API_CLIENT_ID");
        runner.withPropertyValues("amanahfi.cbdc.journeys.iam.enabled=true",
                        "amanahfi.cbdc.journeys.iam.issuer-uri=" + iss,
                        "amanahfi.cbdc.journeys.security.expected-issuer=" + iss,
                        "amanahfi.cbdc.journeys.security.expected-audience=cbdc-wallet-api",
                        "amanahfi.cbdc.journeys.security.keycloak-client-id=other-client")
                .run(ctx -> assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID"));
    }

    /** ADR-019 Accepted: step-up threshold per wallet tier, falling back to the 1,000 AED default; negatives rejected. */
    @Test
    void stepUpThresholdFollowsTheWalletTier() {
        CbdcIamProperties p = new CbdcIamProperties();
        p.setIssuerUri("https://iam.cbdc.test/realms/cbdc");
        assertThat(p.stepUpThresholdFor("TIER_1")).isEqualTo(100_000L);
        assertThat(p.stepUpThresholdFor(null)).isEqualTo(100_000L);
        p.setStepUpThresholdByTier(java.util.Map.of("TIER_1", 50_000L, "TIER_3", 500_000L));
        assertThat(p.stepUpThresholdFor("TIER_1")).isEqualTo(50_000L);
        assertThat(p.stepUpThresholdFor("tier_3")).isEqualTo(500_000L);
        assertThat(p.stepUpThresholdFor("TIER_2")).isEqualTo(100_000L);
        p.setStepUpThresholdByTier(java.util.Map.of("TIER_2", -1L));
        assertThat(p.validationErrors("https://iam.cbdc.test/realms/cbdc", "cbdc-wallet-api")).singleElement()
                .asString().contains("CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR");
    }
}
