package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcFapi2SecurityProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcSecurityConfigValidator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** All security settings are loaded from application.yml into CbdcFapi2SecurityProperties and validated there. */
class CbdcSecurityConfigValidationUnitTest {

    private static CbdcFapi2SecurityProperties complete() {
        CbdcFapi2SecurityProperties p = new CbdcFapi2SecurityProperties();
        p.setExpectedIssuer("https://issuer.example.test/realms/cbdc");
        p.setExpectedAudience("cbdc-journeys");
        p.setTrustedPublicKeysSpki(Map.of("k1", "MIIB"));
        return p;
    }

    @Test
    void missingRequiredVariablesAreNamedByTheirEnvironmentKeys() {
        assertThatThrownBy(() -> new CbdcFapi2SecurityProperties().validateRequired())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CBDC_JOURNEYS_JWT_ISSUER")
                .hasMessageContaining("CBDC_JOURNEYS_JWT_AUDIENCE")
                .hasMessageContaining("CBDC_JWT_PUBLIC_KEY_SPKI");
        CbdcFapi2SecurityProperties noAudience = complete();
        noAudience.setExpectedAudience("  ");
        assertThatThrownBy(noAudience::validateRequired).hasMessageContaining("CBDC_JOURNEYS_JWT_AUDIENCE")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("CBDC_JOURNEYS_JWT_ISSUER"));
    }

    @Test
    void invalidValuesAreRejected() {
        CbdcFapi2SecurityProperties badClient = complete();
        badClient.setKeycloakClientId("cbdc journeys");
        assertThatThrownBy(badClient::validateRequired).hasMessageContaining("CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID");
        CbdcFapi2SecurityProperties badTtl = complete();
        badTtl.setJtiTtlSeconds(0);
        assertThatThrownBy(badTtl::validateRequired).hasMessageContaining("jti-ttl-seconds");
        CbdcFapi2SecurityProperties badSkew = complete();
        badSkew.setMaxDpopIatSkewSeconds(-1);
        assertThatThrownBy(badSkew::validateRequired).hasMessageContaining("max-dpop-iat-skew-seconds");
        CbdcFapi2SecurityProperties badCache = complete();
        badCache.setJtiCacheMaxEntries(0);
        assertThatThrownBy(badCache::validateRequired).hasMessageContaining("jti-cache-max-entries");
    }

    @Test
    void completeConfigurationPassesAndClientDefaultsToAudience() {
        assertThatCode(() -> complete().validateRequired()).doesNotThrowAnyException();
        assertThat(complete().effectiveKeycloakClientId()).isEqualTo("cbdc-journeys");
        assertThat(complete().isFailFastOnMissingConfig()).isTrue();
    }

    @Configuration
    @EnableConfigurationProperties(CbdcFapi2SecurityProperties.class)
    @Import(CbdcSecurityConfigValidator.class)
    static class ValidatorOnly {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(ValidatorOnly.class);

    @Test
    void applicationRefusesToStartWhenARequiredVariableIsMissing() {
        runner.withPropertyValues(
                        "amanahfi.cbdc.journeys.security.expected-audience=cbdc-journeys",
                        "amanahfi.cbdc.journeys.security.trusted-public-keys-spki.k1=MIIB")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    assertThat(ctx.getStartupFailure()).rootCause().hasMessageContaining("CBDC_JOURNEYS_JWT_ISSUER");
                });
    }

    @Test
    void applicationStartsWithCompleteConfigOrWhenFailFastIsExplicitlyDisabled() {
        runner.withPropertyValues(
                        "amanahfi.cbdc.journeys.security.expected-issuer=https://issuer.example.test/realms/cbdc",
                        "amanahfi.cbdc.journeys.security.expected-audience=cbdc-journeys",
                        "amanahfi.cbdc.journeys.security.trusted-public-keys-spki.k1=MIIB")
                .run(ctx -> assertThat(ctx).hasNotFailed());
        runner.withPropertyValues("amanahfi.cbdc.journeys.security.fail-fast-on-missing-config=false")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
